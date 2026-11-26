/*
 * ble.c - Servidor GATT con NimBLE.
 *
 * Servicio propio 7a1c0001-5e2d-4b6a-9f3e-53656564324f con 7 características:
 *   datos    (read/notify)        lecturas + estado de actuadores
 *   control  (write, cifrado)     órdenes a actuadores -> control_submit()
 *   wifi     (write, cifrado)     {"ssid","pass"}  (nunca se puede leer)
 *   adafruit (write, cifrado)     {"user","key"}   (nunca se puede leer)
 *   config   (read/write, cifrado) umbrales, tiempos y calibración
 *   comando  (write, cifrado)     reiniciar / calibrar_seco / calibrar_mojado
 *   estado   (read/notify)        red, MQTT, versión y último error
 *
 * Las características cifradas requieren emparejamiento con passkey fijo
 * (BLE_PASSKEY en config.h) y MITM.
 */
#include "ble.h"

#include <string.h>
#include <strings.h>
#include <stdio.h>
#include <ctype.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "esp_log.h"
#include "esp_timer.h"
#include "esp_system.h"
#include "cJSON.h"

#include "nimble/nimble_port.h"
#include "nimble/nimble_port_freertos.h"
#include "host/ble_hs.h"
#include "host/util/util.h"
#include "services/gap/ble_svc_gap.h"
#include "services/gatt/ble_svc_gatt.h"

#include "config.h"
#include "control.h"
#include "wifi_mqtt.h"

static const char *TAG = "ble";

/* Lo provee NimBLE (store/config) pero no tiene header público */
void ble_store_config_init(void);

/* UUID base: 7a1cXXXX-5e2d-4b6a-9f3e-53656564324f (bytes en orden little-endian) */
#define S2G_UUID(x) BLE_UUID128_INIT(0x4f, 0x32, 0x64, 0x65, 0x65, 0x53, 0x3e, 0x9f, \
                                     0x6a, 0x4b, 0x2d, 0x5e, ((x) & 0xff), ((x) >> 8), 0x1c, 0x7a)

static const ble_uuid128_t s_uuid_svc      = S2G_UUID(0x0001);
static const ble_uuid128_t s_uuid_datos    = S2G_UUID(0x0002);
static const ble_uuid128_t s_uuid_control  = S2G_UUID(0x0003);
static const ble_uuid128_t s_uuid_wifi     = S2G_UUID(0x0004);
static const ble_uuid128_t s_uuid_adafruit = S2G_UUID(0x0005);
static const ble_uuid128_t s_uuid_config   = S2G_UUID(0x0006);
static const ble_uuid128_t s_uuid_comando  = S2G_UUID(0x0007);
static const ble_uuid128_t s_uuid_estado   = S2G_UUID(0x0008);

typedef enum {
    CHR_DATOS = 0,
    CHR_CONTROL,
    CHR_WIFI,
    CHR_ADAFRUIT,
    CHR_CONFIG,
    CHR_COMANDO,
    CHR_ESTADO,
} chr_id_t;

static const char *const s_chr_names[] = {
    "datos", "control", "wifi", "adafruit", "config", "comando", "estado",
};

#define BN_DATOS   (1u << 0)
#define BN_ESTADO  (1u << 1)

static uint16_t s_datos_handle;
static uint16_t s_estado_handle;
static uint8_t  s_own_addr_type;
static volatile uint16_t s_conn = BLE_HS_CONN_HANDLE_NONE;
static volatile bool s_connected;
static volatile bool s_sub_datos, s_sub_estado;
static volatile uint16_t s_mtu = 23;
static bool s_mtu_warned;
static TaskHandle_t s_notify_task;
static esp_timer_handle_t s_restart_timer;

/* Último resultado de una escritura (se muestra en "estado") */
static portMUX_TYPE s_msg_mux = portMUX_INITIALIZER_UNLOCKED;
static char    s_msg[128];
static bool    s_msg_is_error;
static int64_t s_msg_time_us;

/* Buffers de trabajo (solo los usa la tarea host de NimBLE o la de notificación,
 * por eso hay uno para cada una) */
static char s_rw_buf[BLE_MAX_WRITE_LEN + 1];
static char s_read_buf[600];
static char s_notify_buf[600];

static int gatt_access_cb(uint16_t conn_handle, uint16_t attr_handle,
                          struct ble_gatt_access_ctxt *ctxt, void *arg);
static int dsc_access_cb(uint16_t conn_handle, uint16_t attr_handle,
                         struct ble_gatt_access_ctxt *ctxt, void *arg);
static void advertise(void);

/* Descriptor 0x2901 (descripción de usuario) con el nombre de la característica */
#define USER_DESC(name)                                                     \
    (struct ble_gatt_dsc_def[]) {                                           \
        { .uuid = BLE_UUID16_DECLARE(0x2901), .att_flags = BLE_ATT_F_READ,  \
          .access_cb = dsc_access_cb, .arg = (void *)(name) },              \
        { 0 }                                                               \
    }

#define F_WRITE_SECURE (BLE_GATT_CHR_F_WRITE | BLE_GATT_CHR_F_WRITE_ENC | BLE_GATT_CHR_F_WRITE_AUTHEN)
#define F_READ_SECURE  (BLE_GATT_CHR_F_READ | BLE_GATT_CHR_F_READ_ENC | BLE_GATT_CHR_F_READ_AUTHEN)

static const struct ble_gatt_svc_def s_services[] = {
    {
        .type = BLE_GATT_SVC_TYPE_PRIMARY,
        .uuid = &s_uuid_svc.u,
        .characteristics = (struct ble_gatt_chr_def[]) {
            {
                .uuid = &s_uuid_datos.u, .access_cb = gatt_access_cb, .arg = (void *)CHR_DATOS,
                .flags = BLE_GATT_CHR_F_READ | BLE_GATT_CHR_F_NOTIFY,
                .val_handle = &s_datos_handle, .descriptors = USER_DESC("datos"),
            },
            {
                .uuid = &s_uuid_control.u, .access_cb = gatt_access_cb, .arg = (void *)CHR_CONTROL,
                .flags = F_WRITE_SECURE, .descriptors = USER_DESC("control"),
            },
            {
                .uuid = &s_uuid_wifi.u, .access_cb = gatt_access_cb, .arg = (void *)CHR_WIFI,
                .flags = F_WRITE_SECURE, .descriptors = USER_DESC("wifi"),
            },
            {
                .uuid = &s_uuid_adafruit.u, .access_cb = gatt_access_cb, .arg = (void *)CHR_ADAFRUIT,
                .flags = F_WRITE_SECURE, .descriptors = USER_DESC("adafruit"),
            },
            {
                .uuid = &s_uuid_config.u, .access_cb = gatt_access_cb, .arg = (void *)CHR_CONFIG,
                .flags = F_READ_SECURE | F_WRITE_SECURE, .descriptors = USER_DESC("config"),
            },
            {
                .uuid = &s_uuid_comando.u, .access_cb = gatt_access_cb, .arg = (void *)CHR_COMANDO,
                .flags = F_WRITE_SECURE, .descriptors = USER_DESC("comando"),
            },
            {
                .uuid = &s_uuid_estado.u, .access_cb = gatt_access_cb, .arg = (void *)CHR_ESTADO,
                .flags = BLE_GATT_CHR_F_READ | BLE_GATT_CHR_F_NOTIFY,
                .val_handle = &s_estado_handle, .descriptors = USER_DESC("estado"),
            },
            { 0 },
        },
    },
    { 0 },
};

/* ======================================================================= */
/* Mensajes de resultado                                                   */
/* ======================================================================= */

static void report(bool is_error, const char *chr, const char *msg)
{
    portENTER_CRITICAL(&s_msg_mux);
    snprintf(s_msg, sizeof(s_msg), "%s: %s", chr, msg);
    s_msg_is_error = is_error;
    s_msg_time_us = esp_timer_get_time();
    portEXIT_CRITICAL(&s_msg_mux);
    if (is_error) {
        ESP_LOGW(TAG, "Escritura inválida en '%s': %s", chr, msg);
    } else {
        ESP_LOGI(TAG, "'%s': %s", chr, msg);
    }
    ble_notify_status_now();
}

#define REPORT_ERR(chr, msg) report(true, s_chr_names[chr], msg)
#define REPORT_OK(chr, msg)  report(false, s_chr_names[chr], msg)

/* ======================================================================= */
/* JSON de "estado"                                                        */
/* ======================================================================= */

static int build_status_json(char *buf, size_t len)
{
    net_status_t st;
    wifi_mqtt_get_status(&st);

    cJSON *o = cJSON_CreateObject();
    if (o == NULL) {
        return snprintf(buf, len, "{\"error\":\"sin memoria\"}");
    }
    cJSON_AddStringToObject(o, "wifi", !st.wifi_configured ? "sin_config"
                                       : st.wifi_connected ? "conectado" : "desconectado");
    cJSON_AddStringToObject(o, "ssid", st.ssid);
    cJSON_AddStringToObject(o, "ip", st.ip);
    if (st.wifi_connected) {
        cJSON_AddNumberToObject(o, "rssi", st.rssi);
    }
    cJSON_AddStringToObject(o, "mqtt", !st.mqtt_configured ? "sin_config"
                                       : st.mqtt_connected ? "conectado" : "desconectado");
    cJSON_AddStringToObject(o, "aio_user", st.aio_user);
    cJSON_AddNumberToObject(o, "mqtt_pub", st.mqtt_published);
    cJSON_AddNumberToObject(o, "mqtt_ack", st.mqtt_confirmed);
    cJSON_AddStringToObject(o, "fw", FW_VERSION);
    cJSON_AddNumberToObject(o, "uptime_s", (double)(esp_timer_get_time() / 1000000));

    char msg[sizeof(s_msg)];
    bool is_err;
    int64_t when;
    portENTER_CRITICAL(&s_msg_mux);
    memcpy(msg, s_msg, sizeof(msg));
    is_err = s_msg_is_error;
    when = s_msg_time_us;
    portEXIT_CRITICAL(&s_msg_mux);
    if (msg[0] && esp_timer_get_time() - when < (int64_t)BLE_MSG_VISIBLE_S * 1000000) {
        cJSON_AddStringToObject(o, is_err ? "error" : "ok", msg);
    }

    int n = -1;
    if (cJSON_PrintPreallocated(o, buf, (int)len, false)) {
        n = (int)strlen(buf);
    } else {
        n = snprintf(buf, len, "{\"error\":\"estado demasiado largo\"}");
    }
    cJSON_Delete(o);
    return n;
}

/* ======================================================================= */
/* Escrituras                                                              */
/* ======================================================================= */

static const char *json_str(const cJSON *root, const char *key)
{
    const cJSON *it = cJSON_GetObjectItemCaseSensitive(root, key);
    return cJSON_IsString(it) ? it->valuestring : NULL;
}

static void handle_control(const char *json)
{
    cJSON *root = cJSON_Parse(json);
    if (root == NULL || !cJSON_IsObject(root)) {
        cJSON_Delete(root);
        REPORT_ERR(CHR_CONTROL, "JSON invalido");
        return;
    }
    control_cmd_t cmd = { .source = CMD_SRC_BLE };
    char err[96] = "";
    const char *act = json_str(root, "actuador");
    const char *acc = json_str(root, "accion");

    if (!control_parse_actuator(act, &cmd.actuator)) {
        REPORT_ERR(CHR_CONTROL, "'actuador' debe ser bomba, inyector, extractor o todos");
    } else if (!control_parse_action(acc, &cmd.action)) {
        REPORT_ERR(CHR_CONTROL, "'accion' debe ser regar, on, off o auto");
    } else {
        if (cmd.action == CMD_WATER) {
            const cJSON *sec = cJSON_GetObjectItemCaseSensitive(root, "segundos");
            if (!cJSON_IsNumber(sec) || sec->valuedouble < 1) {
                REPORT_ERR(CHR_CONTROL, "'regar' necesita 'segundos' (numero >= 1)");
                cJSON_Delete(root);
                return;
            }
            cmd.seconds = (sec->valuedouble > 100000) ? 100000 : (uint32_t)sec->valuedouble;
        }
        if (control_submit(&cmd, err, sizeof(err)) != ESP_OK) {
            REPORT_ERR(CHR_CONTROL, err);
        } else {
            REPORT_OK(CHR_CONTROL, "orden aceptada");
        }
    }
    cJSON_Delete(root);
}

static void handle_wifi(const char *json)
{
    cJSON *root = cJSON_Parse(json);
    const char *ssid = root ? json_str(root, "ssid") : NULL;
    const char *pass = root ? json_str(root, "pass") : NULL;
    if (ssid == NULL) {
        REPORT_ERR(CHR_WIFI, "se requiere {\"ssid\":\"...\",\"pass\":\"...\"}");
    } else if (wifi_mqtt_set_wifi(ssid, pass ? pass : "") != ESP_OK) {
        REPORT_ERR(CHR_WIFI, "ssid de 1-32 caracteres y pass vacia o de 8-64");
    } else {
        REPORT_OK(CHR_WIFI, "credenciales guardadas, reconectando");
    }
    cJSON_Delete(root);
}

static void handle_adafruit(const char *json)
{
    cJSON *root = cJSON_Parse(json);
    const char *user = root ? json_str(root, "user") : NULL;
    const char *key  = root ? json_str(root, "key") : NULL;
    if (user == NULL || key == NULL) {
        REPORT_ERR(CHR_ADAFRUIT, "se requiere {\"user\":\"...\",\"key\":\"...\"}");
    } else if (wifi_mqtt_set_aio(user, key) != ESP_OK) {
        REPORT_ERR(CHR_ADAFRUIT, "user/key vacios o demasiado largos");
    } else {
        REPORT_OK(CHR_ADAFRUIT, "credenciales guardadas, reiniciando MQTT");
    }
    cJSON_Delete(root);
}

static void handle_config(const char *json)
{
    char err[96] = "";
    if (control_config_from_json(json, err, sizeof(err)) != ESP_OK) {
        REPORT_ERR(CHR_CONFIG, err[0] ? err : "no se pudo guardar");
    } else {
        REPORT_OK(CHR_CONFIG, "configuracion guardada");
    }
}

static void restart_cb(void *arg)
{
    (void)arg;
    esp_restart();
}

static void handle_comando(char *txt)
{
    /* Acepta texto plano ("reiniciar") o JSON {"comando":"reiniciar"} */
    char cmd[32] = "";
    cJSON *root = NULL;
    if (txt[0] == '{' && (root = cJSON_Parse(txt)) != NULL) {
        const char *c = json_str(root, "comando");
        if (c) {
            strlcpy(cmd, c, sizeof(cmd));
        }
        cJSON_Delete(root);
    } else {
        strlcpy(cmd, txt, sizeof(cmd));
    }
    /* recorta espacios y saltos de línea */
    size_t n = strlen(cmd);
    while (n > 0 && isspace((unsigned char)cmd[n - 1])) cmd[--n] = '\0';
    char *p = cmd;
    while (*p && isspace((unsigned char)*p)) p++;

    if (strcasecmp(p, "reiniciar") == 0) {
        REPORT_OK(CHR_COMANDO, "reiniciando en 1 s");
        esp_timer_start_once(s_restart_timer, 1000000);
    } else if (strcasecmp(p, "calibrar_seco") == 0 || strcasecmp(p, "calibrar_mojado") == 0) {
        const bool dry = (strcasecmp(p, "calibrar_seco") == 0);
        control_cmd_t c = { .source = CMD_SRC_BLE, .actuator = ACT_ALL,
                            .action = dry ? CMD_CAL_DRY : CMD_CAL_WET };
        char err[96] = "";
        if (control_submit(&c, err, sizeof(err)) != ESP_OK) {
            REPORT_ERR(CHR_COMANDO, err);
        } else {
            REPORT_OK(CHR_COMANDO, dry ? "calibrando seco (ver config)" : "calibrando mojado (ver config)");
        }
    } else {
        REPORT_ERR(CHR_COMANDO, "comandos validos: reiniciar, calibrar_seco, calibrar_mojado");
    }
}

/* ======================================================================= */
/* Callbacks GATT                                                          */
/* ======================================================================= */

static int dsc_access_cb(uint16_t conn_handle, uint16_t attr_handle,
                         struct ble_gatt_access_ctxt *ctxt, void *arg)
{
    (void)conn_handle;
    (void)attr_handle;
    if (ctxt->op != BLE_GATT_ACCESS_OP_READ_DSC) {
        return BLE_ATT_ERR_UNLIKELY;
    }
    const char *name = arg;
    return os_mbuf_append(ctxt->om, name, strlen(name)) == 0 ? 0 : BLE_ATT_ERR_INSUFFICIENT_RES;
}

static int gatt_access_cb(uint16_t conn_handle, uint16_t attr_handle,
                          struct ble_gatt_access_ctxt *ctxt, void *arg)
{
    (void)conn_handle;
    (void)attr_handle;
    const chr_id_t id = (chr_id_t)(intptr_t)arg;

    if (ctxt->op == BLE_GATT_ACCESS_OP_READ_CHR) {
        int n;
        switch (id) {
        case CHR_DATOS:  n = control_data_to_json(s_read_buf, sizeof(s_read_buf)); break;
        case CHR_CONFIG: n = control_config_to_json(s_read_buf, sizeof(s_read_buf)); break;
        case CHR_ESTADO: n = build_status_json(s_read_buf, sizeof(s_read_buf)); break;
        default:         return BLE_ATT_ERR_READ_NOT_PERMITTED;   /* wifi/adafruit nunca se leen */
        }
        if (n < 0) {
            return BLE_ATT_ERR_UNLIKELY;
        }
        return os_mbuf_append(ctxt->om, s_read_buf, n) == 0 ? 0 : BLE_ATT_ERR_INSUFFICIENT_RES;
    }

    if (ctxt->op == BLE_GATT_ACCESS_OP_WRITE_CHR) {
        const uint16_t len = OS_MBUF_PKTLEN(ctxt->om);
        if (len == 0 || len > BLE_MAX_WRITE_LEN) {
            REPORT_ERR(id, "longitud invalida");
            return BLE_ATT_ERR_INVALID_ATTR_VALUE_LEN;
        }
        uint16_t out_len = 0;
        if (ble_hs_mbuf_to_flat(ctxt->om, s_rw_buf, BLE_MAX_WRITE_LEN, &out_len) != 0) {
            return BLE_ATT_ERR_UNLIKELY;
        }
        s_rw_buf[out_len] = '\0';

        switch (id) {
        case CHR_CONTROL:  handle_control(s_rw_buf); break;
        case CHR_WIFI:     handle_wifi(s_rw_buf); break;
        case CHR_ADAFRUIT: handle_adafruit(s_rw_buf); break;
        case CHR_CONFIG:   handle_config(s_rw_buf); break;
        case CHR_COMANDO:  handle_comando(s_rw_buf); break;
        default:           return BLE_ATT_ERR_WRITE_NOT_PERMITTED;
        }
        /* Se borra el buffer: puede contener la contraseña o la AIO key */
        memset(s_rw_buf, 0, out_len);
        return 0;
    }
    return BLE_ATT_ERR_UNLIKELY;
}

/* ======================================================================= */
/* GAP                                                                     */
/* ======================================================================= */

static int gap_event(struct ble_gap_event *event, void *arg)
{
    (void)arg;
    switch (event->type) {
    case BLE_GAP_EVENT_CONNECT:
        if (event->connect.status == 0) {
            s_conn = event->connect.conn_handle;
            s_connected = true;
            s_mtu = 23;
            s_mtu_warned = false;
            ESP_LOGI(TAG, "Cliente BLE conectado (handle %d)", s_conn);
        } else {
            ESP_LOGW(TAG, "Conexión fallida (%d), se reanuda la publicidad", event->connect.status);
            advertise();
        }
        break;

    case BLE_GAP_EVENT_DISCONNECT:
        ESP_LOGI(TAG, "Cliente BLE desconectado (motivo 0x%x)", event->disconnect.reason);
        s_connected = false;
        s_sub_datos = false;
        s_sub_estado = false;
        s_conn = BLE_HS_CONN_HANDLE_NONE;
        advertise();
        break;

    case BLE_GAP_EVENT_ADV_COMPLETE:
        advertise();
        break;

    case BLE_GAP_EVENT_SUBSCRIBE:
        if (event->subscribe.attr_handle == s_datos_handle) {
            s_sub_datos = event->subscribe.cur_notify;
            if (s_sub_datos) ble_notify_data_now();
        } else if (event->subscribe.attr_handle == s_estado_handle) {
            s_sub_estado = event->subscribe.cur_notify;
            if (s_sub_estado) ble_notify_status_now();
        }
        break;

    case BLE_GAP_EVENT_MTU:
        s_mtu = event->mtu.value;
        ESP_LOGI(TAG, "MTU negociado: %d", s_mtu);
        break;

    case BLE_GAP_EVENT_ENC_CHANGE:
        if (event->enc_change.status == 0) {
            ESP_LOGI(TAG, "Enlace cifrado (emparejamiento correcto)");
        } else {
            ESP_LOGW(TAG, "Fallo de cifrado/emparejamiento: %d", event->enc_change.status);
        }
        break;

    case BLE_GAP_EVENT_REPEAT_PAIRING: {
        /* El teléfono olvidó el vínculo: se borra el viejo y se repite */
        struct ble_gap_conn_desc desc;
        if (ble_gap_conn_find(event->repeat_pairing.conn_handle, &desc) == 0) {
            ble_store_util_delete_peer(&desc.peer_id_addr);
        }
        return BLE_GAP_REPEAT_PAIRING_RETRY;
    }

    case BLE_GAP_EVENT_PASSKEY_ACTION:
        if (event->passkey.params.action == BLE_SM_IOACT_DISP) {
            struct ble_sm_io pk = { 0 };
            pk.action = BLE_SM_IOACT_DISP;
            pk.passkey = BLE_PASSKEY;
            ESP_LOGI(TAG, "Emparejamiento solicitado: usa el passkey configurado");
            int rc = ble_sm_inject_io(event->passkey.conn_handle, &pk);
            if (rc != 0) {
                ESP_LOGW(TAG, "ble_sm_inject_io: %d", rc);
            }
        } else {
            ESP_LOGW(TAG, "Acción de passkey no soportada: %d", event->passkey.params.action);
        }
        break;

    default:
        break;
    }
    return 0;
}

static void advertise(void)
{
    struct ble_hs_adv_fields f = { 0 };
    const char *name = ble_svc_gap_device_name();
    f.flags = BLE_HS_ADV_F_DISC_GEN | BLE_HS_ADV_F_BREDR_UNSUP;
    f.tx_pwr_lvl_is_present = 1;
    f.tx_pwr_lvl = BLE_HS_ADV_TX_PWR_LVL_AUTO;
    f.name = (const uint8_t *)name;
    f.name_len = strlen(name);
    f.name_is_complete = 1;
    int rc = ble_gap_adv_set_fields(&f);
    if (rc != 0) {
        ESP_LOGE(TAG, "ble_gap_adv_set_fields: %d", rc);
        return;
    }

    /* El UUID de 128 bits va en la respuesta de escaneo (no cabe junto al nombre) */
    struct ble_hs_adv_fields rsp = { 0 };
    rsp.uuids128 = &s_uuid_svc;
    rsp.num_uuids128 = 1;
    rsp.uuids128_is_complete = 1;
    rc = ble_gap_adv_rsp_set_fields(&rsp);
    if (rc != 0) {
        ESP_LOGE(TAG, "ble_gap_adv_rsp_set_fields: %d", rc);
        return;
    }

    struct ble_gap_adv_params p = { 0 };
    p.conn_mode = BLE_GAP_CONN_MODE_UND;
    p.disc_mode = BLE_GAP_DISC_MODE_GEN;
    rc = ble_gap_adv_start(s_own_addr_type, NULL, BLE_HS_FOREVER, &p, gap_event, NULL);
    if (rc != 0 && rc != BLE_HS_EALREADY) {
        ESP_LOGE(TAG, "ble_gap_adv_start: %d", rc);
    } else {
        ESP_LOGI(TAG, "Publicidad BLE activa como \"%s\"", name);
    }
}

static void on_sync(void)
{
    int rc = ble_hs_util_ensure_addr(0);
    if (rc != 0) {
        ESP_LOGE(TAG, "ble_hs_util_ensure_addr: %d", rc);
        return;
    }
    rc = ble_hs_id_infer_auto(0, &s_own_addr_type);
    if (rc != 0) {
        ESP_LOGE(TAG, "ble_hs_id_infer_auto: %d", rc);
        return;
    }
    advertise();
}

static void on_reset(int reason)
{
    ESP_LOGW(TAG, "Pila BLE reiniciada, motivo %d", reason);
}

static void host_task(void *param)
{
    (void)param;
    nimble_port_run();          /* regresa solo con nimble_port_stop() */
    nimble_port_freertos_deinit();
}

/* ======================================================================= */
/* Notificaciones                                                          */
/* ======================================================================= */

static void send_notify(uint16_t handle, const char *s, int len)
{
    if (len <= 0) {
        return;
    }
    if (len > s_mtu - 3 && !s_mtu_warned) {
        s_mtu_warned = true;
        ESP_LOGW(TAG, "Notificación de %d bytes > MTU-3 (%d): la app debe pedir MTU >= 512", len, s_mtu - 3);
    }
    struct os_mbuf *om = ble_hs_mbuf_from_flat(s, len);
    if (om == NULL) {
        return;
    }
    int rc = ble_gatts_notify_custom(s_conn, handle, om);   /* libera om */
    if (rc != 0) {
        ESP_LOGD(TAG, "ble_gatts_notify_custom: %d", rc);
    }
}

static void notify_task(void *arg)
{
    (void)arg;
    int64_t last_datos = 0;
    for (;;) {
        uint32_t bits = 0;
        xTaskNotifyWait(0, UINT32_MAX, &bits, pdMS_TO_TICKS(BLE_NOTIFY_PERIOD_MS));
        const int64_t now = esp_timer_get_time();
        if (now - last_datos >= (int64_t)BLE_NOTIFY_PERIOD_MS * 1000 - 50000) {
            bits |= BN_DATOS;
        }
        if (!s_connected) {
            continue;
        }
        if ((bits & BN_DATOS) && s_sub_datos) {
            last_datos = now;
            send_notify(s_datos_handle, s_notify_buf, control_data_to_json(s_notify_buf, sizeof(s_notify_buf)));
        }
        if ((bits & BN_ESTADO) && s_sub_estado) {
            send_notify(s_estado_handle, s_notify_buf, build_status_json(s_notify_buf, sizeof(s_notify_buf)));
        }
    }
}

void ble_notify_data_now(void)
{
    if (s_notify_task) {
        xTaskNotify(s_notify_task, BN_DATOS, eSetBits);
    }
}

void ble_notify_status_now(void)
{
    if (s_notify_task) {
        xTaskNotify(s_notify_task, BN_ESTADO, eSetBits);
    }
}

bool ble_is_connected(void)
{
    return s_connected;
}

/* ======================================================================= */
/* Inicialización                                                          */
/* ======================================================================= */

esp_err_t ble_init(void)
{
    esp_err_t err = nimble_port_init();
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "nimble_port_init: %s", esp_err_to_name(err));
        return err;
    }

    ble_hs_cfg.reset_cb = on_reset;
    ble_hs_cfg.sync_cb = on_sync;
    ble_hs_cfg.store_status_cb = ble_store_util_status_rr;

    /* Seguridad: passkey fijo mostrado por el dispositivo, con MITM y bonding */
    ble_hs_cfg.sm_io_cap = BLE_SM_IO_CAP_DISP_ONLY;
    ble_hs_cfg.sm_bonding = 1;
    ble_hs_cfg.sm_mitm = 1;
    ble_hs_cfg.sm_sc = 1;
    ble_hs_cfg.sm_our_key_dist = BLE_SM_PAIR_KEY_DIST_ENC | BLE_SM_PAIR_KEY_DIST_ID;
    ble_hs_cfg.sm_their_key_dist = BLE_SM_PAIR_KEY_DIST_ENC | BLE_SM_PAIR_KEY_DIST_ID;

    ble_svc_gap_init();
    ble_svc_gatt_init();

    int rc = ble_gatts_count_cfg(s_services);
    if (rc == 0) {
        rc = ble_gatts_add_svcs(s_services);
    }
    if (rc != 0) {
        ESP_LOGE(TAG, "Error registrando el servicio GATT: %d", rc);
        return ESP_FAIL;
    }
    rc = ble_svc_gap_device_name_set(DEVICE_NAME);
    if (rc != 0) {
        ESP_LOGW(TAG, "ble_svc_gap_device_name_set: %d", rc);
    }
    ble_store_config_init();

    const esp_timer_create_args_t targs = { .callback = restart_cb, .name = "ble_restart" };
    if ((err = esp_timer_create(&targs, &s_restart_timer)) != ESP_OK) {
        return err;
    }
    if (xTaskCreatePinnedToCore(notify_task, "ble_notify", 4096, NULL, 3, &s_notify_task, 0) != pdPASS) {
        return ESP_ERR_NO_MEM;
    }

    /* Cambios de actuador -> notificación inmediata; cambios de red -> "estado" */
    control_register_change_cb(ble_notify_data_now);
    wifi_mqtt_register_status_cb(ble_notify_status_now);

    nimble_port_freertos_init(host_task);
    ESP_LOGI(TAG, "BLE (NimBLE) iniciado");
    return ESP_OK;
}
