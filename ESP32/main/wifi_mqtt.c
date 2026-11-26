/*
 * wifi_mqtt.c - Wi-Fi (estación), SNTP y MQTT con Adafruit IO.
 *
 * Una tarea "net" concentra todo el trabajo de red:
 *  - (re)conexión Wi-Fi con backoff exponencial,
 *  - arranque/reinicio del cliente MQTT,
 *  - publicación de datos y estados respetando el límite de 30 datos/min.
 * Las órdenes recibidas por MQTT se convierten en control_cmd_t y se envían
 * por control_submit() (la misma función que usa BLE).
 */
#include "wifi_mqtt.h"

#include <string.h>
#include <strings.h>
#include <stdio.h>
#include <stdlib.h>
#include <ctype.h>
#include <time.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "freertos/semphr.h"
#include "esp_wifi.h"
#include "esp_event.h"
#include "esp_netif.h"
#include "esp_netif_sntp.h"
#include "esp_timer.h"
#include "esp_log.h"
#include "mqtt_client.h"

#include "config.h"
#if AIO_USE_TLS
#include "esp_crt_bundle.h"
#endif
#include "storage.h"
#include "control.h"

static const char *TAG = "wifi_mqtt";

/* Bits de notificación de la tarea net */
#define NB_WIFI_RECONFIG   (1u << 0)
#define NB_WIFI_RETRY      (1u << 1)
#define NB_GOT_IP          (1u << 2)
#define NB_MQTT_RESTART    (1u << 3)
#define NB_STATE_CHANGED   (1u << 4)
#define NB_MQTT_CONNECTED  (1u << 5)

/* Feeds de estado (bits) */
enum { ST_PUMP = 0, ST_INJ, ST_EXT, ST_COUNT };
/* Feeds de datos (bits) */
enum { DT_TEMP = 0, DT_HUM, DT_LIGHT, DT_SOIL_AVG, DT_COUNT };

static const char *const s_state_feeds[ST_COUNT] = {
    FEED_ST_PUMP, FEED_ST_INJECTOR, FEED_ST_EXTRACTOR,
};
static const char *const s_data_feeds[DT_COUNT] = {
    FEED_TEMP, FEED_HUM, FEED_LIGHT, FEED_SOIL_AVG,
};
static const char *const s_ctl_feeds[] = {
    FEED_CTL_PUMP, FEED_CTL_INJECTOR, FEED_CTL_EXTRACTOR,
};
#define CTL_COUNT ((int)(sizeof(s_ctl_feeds) / sizeof(s_ctl_feeds[0])))

/* La cuenta gratuita de Adafruit IO admite 10 feeds: no se puede pasar */
_Static_assert(ST_COUNT + DT_COUNT + CTL_COUNT == 10, "Adafruit IO: deben ser exactamente 10 feeds");

#define US_PER_S 1000000LL
#define RATE_RING 64

static TaskHandle_t        s_task;
static esp_netif_t        *s_netif;
static esp_timer_handle_t  s_retry_timer;
static uint32_t            s_backoff_ms = WIFI_RETRY_MIN_MS;
static volatile bool       s_ignore_disconnect;
static SemaphoreHandle_t   s_lock;
static net_status_t        s_st;
static net_status_cb_t     s_status_cb;

static char s_aio_user[STORAGE_AIO_MAX];
static char s_aio_key[STORAGE_AIO_MAX];
static esp_mqtt_client_handle_t s_mqtt;
static volatile int64_t s_mqtt_connected_at;

/* Publicación */
static uint32_t s_state_pending;
static bool     s_data_due;        /* toca publicar el siguiente feed de datos */
static int      s_data_next;       /* siguiente feed de datos en la rotación   */
static char     s_last_state[ST_COUNT][128];
static int64_t  s_rate_ring[RATE_RING];
static int      s_rate_head;
static bool     s_data_deferred_logged;

/* ======================================================================= */
/* Estado compartido                                                       */
/* ======================================================================= */

/* Lee las credenciales (NVS o secrets.h) y publica el usuario en el estado */
static void load_aio_creds(void)
{
    storage_get_aio(s_aio_user, sizeof(s_aio_user), s_aio_key, sizeof(s_aio_key));
    if (s_lock) xSemaphoreTake(s_lock, portMAX_DELAY);
    strlcpy(s_st.aio_user, s_aio_user, sizeof(s_st.aio_user));
    if (s_lock) xSemaphoreGive(s_lock);
}

static void notify_task(uint32_t bits)
{
    if (s_task) {
        xTaskNotify(s_task, bits, eSetBits);
    }
}

static void status_changed(void)
{
    if (s_status_cb) {
        s_status_cb();
    }
}

void wifi_mqtt_get_status(net_status_t *out)
{
    xSemaphoreTake(s_lock, portMAX_DELAY);
    *out = s_st;
    xSemaphoreGive(s_lock);
    if (out->wifi_connected) {
        wifi_ap_record_t ap;
        if (esp_wifi_sta_get_ap_info(&ap) == ESP_OK) {
            out->rssi = ap.rssi;
        }
    }
}

bool wifi_mqtt_is_wifi_connected(void)
{
    return s_st.wifi_connected;
}

bool wifi_mqtt_is_mqtt_connected(void)
{
    return s_st.mqtt_connected;
}

void wifi_mqtt_register_status_cb(net_status_cb_t cb)
{
    s_status_cb = cb;
}

void wifi_mqtt_notify_state_change(void)
{
    notify_task(NB_STATE_CHANGED);
}

/* ======================================================================= */
/* Wi-Fi                                                                   */
/* ======================================================================= */

static void schedule_retry(void)
{
    if (!s_st.wifi_configured) {
        return;
    }
    esp_timer_stop(s_retry_timer);   /* puede no estar activo */
    esp_err_t err = esp_timer_start_once(s_retry_timer, (uint64_t)s_backoff_ms * 1000ULL);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "No se pudo programar el reintento: %s", esp_err_to_name(err));
        return;
    }
    ESP_LOGI(TAG, "Reintento de Wi-Fi en %lu s", (unsigned long)(s_backoff_ms / 1000));
    s_backoff_ms *= 2;
    if (s_backoff_ms > WIFI_RETRY_MAX_MS) {
        s_backoff_ms = WIFI_RETRY_MAX_MS;
    }
}

static void retry_timer_cb(void *arg)
{
    (void)arg;
    notify_task(NB_WIFI_RETRY);
}

static void wifi_event_handler(void *arg, esp_event_base_t base, int32_t id, void *data)
{
    (void)arg;
    if (base == WIFI_EVENT && id == WIFI_EVENT_STA_START) {
        notify_task(NB_WIFI_RETRY);
    } else if (base == WIFI_EVENT && id == WIFI_EVENT_STA_DISCONNECTED) {
        const wifi_event_sta_disconnected_t *d = data;
        const bool was = s_st.wifi_connected;
        xSemaphoreTake(s_lock, portMAX_DELAY);
        s_st.wifi_connected = false;
        s_st.ip[0] = '\0';
        xSemaphoreGive(s_lock);
        if (was) {
            ESP_LOGW(TAG, "Wi-Fi desconectado (motivo %d). El control sigue en modo local", d->reason);
        } else {
            ESP_LOGW(TAG, "No se pudo conectar a la red (motivo %d)", d->reason);
        }
        if (s_ignore_disconnect) {
            s_ignore_disconnect = false;
        } else {
            schedule_retry();
        }
        status_changed();
    } else if (base == IP_EVENT && id == IP_EVENT_STA_GOT_IP) {
        const ip_event_got_ip_t *e = data;
        xSemaphoreTake(s_lock, portMAX_DELAY);
        s_st.wifi_connected = true;
        snprintf(s_st.ip, sizeof(s_st.ip), IPSTR, IP2STR(&e->ip_info.ip));
        xSemaphoreGive(s_lock);
        s_backoff_ms = WIFI_RETRY_MIN_MS;
        ESP_LOGI(TAG, "Wi-Fi conectado, IP %s", s_st.ip);
        notify_task(NB_GOT_IP);
        status_changed();
    }
}

static void apply_wifi_config(void)
{
    char ssid[STORAGE_SSID_MAX], pass[STORAGE_PASS_MAX];
    storage_get_wifi(ssid, sizeof(ssid), pass, sizeof(pass));

    xSemaphoreTake(s_lock, portMAX_DELAY);
    s_st.wifi_configured = (ssid[0] != '\0');
    snprintf(s_st.ssid, sizeof(s_st.ssid), "%s", ssid);
    xSemaphoreGive(s_lock);

    if (!s_st.wifi_configured) {
        ESP_LOGW(TAG, "Sin credenciales Wi-Fi en NVS: funcionando en modo local. Configúralas por BLE");
        return;
    }
    wifi_config_t wc = { 0 };
    strlcpy((char *)wc.sta.ssid, ssid, sizeof(wc.sta.ssid));
    strlcpy((char *)wc.sta.password, pass, sizeof(wc.sta.password));
    wc.sta.threshold.authmode = (pass[0] == '\0') ? WIFI_AUTH_OPEN : WIFI_AUTH_WPA_PSK;
    wc.sta.pmf_cfg.capable = true;
    wc.sta.pmf_cfg.required = false;
    wc.sta.sae_pwe_h2e = WPA3_SAE_PWE_BOTH;
    esp_err_t err = esp_wifi_set_config(WIFI_IF_STA, &wc);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "esp_wifi_set_config: %s", esp_err_to_name(err));
    } else {
        ESP_LOGI(TAG, "Red Wi-Fi configurada: \"%s\"", ssid);
    }
    memset(pass, 0, sizeof(pass));
}

static void do_wifi_connect(void)
{
    if (!s_st.wifi_configured || s_st.wifi_connected) {
        return;
    }
    esp_err_t err = esp_wifi_connect();
    if (err != ESP_OK) {
        ESP_LOGW(TAG, "esp_wifi_connect: %s", esp_err_to_name(err));
        schedule_retry();
    }
}

static void do_wifi_reconfig(void)
{
    esp_timer_stop(s_retry_timer);
    s_backoff_ms = WIFI_RETRY_MIN_MS;
    if (s_st.wifi_connected) {
        s_ignore_disconnect = true;   /* esta desconexión es intencional */
        esp_wifi_disconnect();
        vTaskDelay(pdMS_TO_TICKS(200));
    }
    apply_wifi_config();
    do_wifi_connect();
}

/* ======================================================================= */
/* SNTP                                                                    */
/* ======================================================================= */

static void time_sync_cb(struct timeval *tv)
{
    (void)tv;
    time_t now = time(NULL);
    struct tm tm;
    localtime_r(&now, &tm);
    ESP_LOGI(TAG, "Hora sincronizada por SNTP: %02d:%02d:%02d (Tijuana)", tm.tm_hour, tm.tm_min, tm.tm_sec);
}

static void start_sntp_once(void)
{
    static bool started;
    if (started) {
        return;
    }
    esp_sntp_config_t cfg = ESP_NETIF_SNTP_DEFAULT_CONFIG(SNTP_SERVER);
    cfg.sync_cb = time_sync_cb;
    esp_err_t err = esp_netif_sntp_init(&cfg);
    if (err == ESP_OK) {
        started = true;
        ESP_LOGI(TAG, "SNTP iniciado (%s)", SNTP_SERVER);
    } else {
        ESP_LOGE(TAG, "esp_netif_sntp_init: %s", esp_err_to_name(err));
    }
}

/* ======================================================================= */
/* Límite de publicaciones (ventana deslizante de 60 s)                    */
/* ======================================================================= */

static int rate_count(int64_t now)
{
    int c = 0;
    for (int i = 0; i < RATE_RING; i++) {
        if (s_rate_ring[i] != 0 && now - s_rate_ring[i] < 60 * US_PER_S) {
            c++;
        }
    }
    return c;
}

static void rate_record(int64_t now)
{
    s_rate_ring[s_rate_head] = now;
    s_rate_head = (s_rate_head + 1) % RATE_RING;
}

/* ======================================================================= */
/* MQTT                                                                    */
/* ======================================================================= */

static bool mqtt_publish(const char *feed, const char *suffix, const char *payload, int len, int qos)
{
    if (s_mqtt == NULL || !s_st.mqtt_connected) {
        return false;
    }
    char topic[128];
    snprintf(topic, sizeof(topic), "%s/feeds/%s%s", s_aio_user, feed, suffix ? suffix : "");
    const int64_t now = esp_timer_get_time();
    int id = esp_mqtt_client_publish(s_mqtt, topic, payload, len, qos, 0);
    rate_record(now);
    xSemaphoreTake(s_lock, portMAX_DELAY);
    if (id < 0) {
        s_st.mqtt_failed++;
    } else if (qos > 0) {
        s_st.mqtt_published++;
    }
    xSemaphoreGive(s_lock);
    if (id < 0) {
        ESP_LOGW(TAG, "Fallo al publicar en %s", topic);
        return false;
    }
    ESP_LOGD(TAG, "PUB %s = %s", topic, payload);
    return true;
}

/* Normaliza el texto recibido (sin espacios, mayúsculas) */
static void normalize(char *s)
{
    char *start = s;
    while (*start && isspace((unsigned char)*start)) start++;
    if (start != s) memmove(s, start, strlen(start) + 1);
    size_t n = strlen(s);
    while (n > 0 && isspace((unsigned char)s[n - 1])) s[--n] = '\0';
    for (char *p = s; *p; p++) *p = (char)toupper((unsigned char)*p);
}

static void handle_control_message(const char *feed, char *payload)
{
    normalize(payload);
    control_cmd_t cmd = { .source = CMD_SRC_MQTT };
    char err[96] = "";

    if (strcmp(feed, FEED_CTL_PUMP) == 0) {
        if (esp_timer_get_time() - s_mqtt_connected_at < (int64_t)AIO_IGNORE_PUMP_AFTER_CONNECT_MS * 1000) {
            ESP_LOGW(TAG, "control-bomba ignorado tras la reconexión (valor guardado \"%s\")", payload);
            return;
        }
        char *end = NULL;
        long n = strtol(payload, &end, 10);
        if (end == payload || *end != '\0') {
            ESP_LOGW(TAG, "control-bomba: \"%s\" no es un número", payload);
            return;
        }
        if (n == 0) {
            return;   /* valor de "soltar" del botón momentáneo */
        }
        cmd.actuator = ACT_PUMP;
        cmd.action = CMD_WATER;
        cmd.seconds = (n < 0) ? 0 : (uint32_t)n;
    } else if (strcmp(feed, FEED_CTL_INJECTOR) == 0 || strcmp(feed, FEED_CTL_EXTRACTOR) == 0) {
        cmd.actuator = (strcmp(feed, FEED_CTL_INJECTOR) == 0) ? ACT_INJECTOR : ACT_EXTRACTOR;
        if (!control_parse_action(payload, &cmd.action) || cmd.action == CMD_WATER) {
            ESP_LOGW(TAG, "%s: valor \"%s\" inválido (usa ON, OFF o AUTO)", feed, payload);
            return;
        }
    } else {
        return;
    }

    if (control_submit(&cmd, err, sizeof(err)) != ESP_OK) {
        ESP_LOGW(TAG, "Orden de Adafruit IO rechazada (%s = %s): %s", feed, payload, err);
    } else {
        ESP_LOGI(TAG, "Orden de Adafruit IO aceptada: %s = %s", feed, payload);
    }
}

static void handle_mqtt_data(esp_mqtt_event_handle_t ev)
{
    /* Los mensajes de control son cortos: se ignoran los fragmentados */
    if (ev->current_data_offset != 0 || ev->data_len != ev->total_data_len) {
        return;
    }
    char topic[128], payload[96];
    if (ev->topic_len <= 0 || ev->topic_len >= (int)sizeof(topic)) {
        ESP_LOGW(TAG, "Tema MQTT demasiado largo, ignorado");
        return;
    }
    memcpy(topic, ev->topic, ev->topic_len);
    topic[ev->topic_len] = '\0';
    if (ev->data_len >= (int)sizeof(payload)) {
        /* Los avisos de Adafruit (/errors, /throttle) suelen ser largos: se
         * muestran recortados. Una orden de control larga se descarta. */
        if (strstr(topic, "/errors") || strstr(topic, "/throttle")) {
            ESP_LOGE(TAG, "Adafruit IO (%s): %.*s", strstr(topic, "/errors") ? "error" : "límite",
                     ev->data_len > 200 ? 200 : ev->data_len, ev->data);
        } else {
            ESP_LOGW(TAG, "Mensaje MQTT demasiado largo en %s, ignorado", topic);
        }
        return;
    }
    memcpy(payload, ev->data, ev->data_len);
    payload[ev->data_len] = '\0';

    xSemaphoreTake(s_lock, portMAX_DELAY);
    s_st.mqtt_received++;
    xSemaphoreGive(s_lock);

    const char *p = strstr(topic, "/feeds/");
    if (p) {
        handle_control_message(p + strlen("/feeds/"), payload);
    } else if (strstr(topic, "/throttle")) {
        ESP_LOGW(TAG, "Adafruit IO avisa límite de velocidad: %s", payload);
    } else if (strstr(topic, "/errors")) {
        ESP_LOGE(TAG, "Adafruit IO reporta error: %s", payload);
    }
}

static void mqtt_event_handler(void *args, esp_event_base_t base, int32_t event_id, void *event_data)
{
    (void)args;
    (void)base;
    esp_mqtt_event_handle_t ev = event_data;
    switch ((esp_mqtt_event_id_t)event_id) {
    case MQTT_EVENT_CONNECTED:
        s_mqtt_connected_at = esp_timer_get_time();
        xSemaphoreTake(s_lock, portMAX_DELAY);
        s_st.mqtt_connected = true;
        xSemaphoreGive(s_lock);
        ESP_LOGI(TAG, "MQTT conectado a Adafruit IO");
        notify_task(NB_MQTT_CONNECTED);
        status_changed();
        break;
    case MQTT_EVENT_DISCONNECTED:
        xSemaphoreTake(s_lock, portMAX_DELAY);
        s_st.mqtt_connected = false;
        xSemaphoreGive(s_lock);
        ESP_LOGW(TAG, "MQTT desconectado");
        status_changed();
        break;
    case MQTT_EVENT_PUBLISHED:
        xSemaphoreTake(s_lock, portMAX_DELAY);
        s_st.mqtt_confirmed++;
        xSemaphoreGive(s_lock);
        break;
    case MQTT_EVENT_DATA:
        handle_mqtt_data(ev);
        break;
    case MQTT_EVENT_ERROR:
        if (ev->error_handle) {
            if (ev->error_handle->error_type == MQTT_ERROR_TYPE_CONNECTION_REFUSED) {
                ESP_LOGE(TAG, "MQTT rechazado (código %d): revisa usuario y AIO key",
                         ev->error_handle->connect_return_code);
            } else if (ev->error_handle->error_type == MQTT_ERROR_TYPE_TCP_TRANSPORT) {
                ESP_LOGE(TAG, "Error de transporte MQTT: esp-tls 0x%x, errno %d",
                         ev->error_handle->esp_tls_last_esp_err, ev->error_handle->esp_transport_sock_errno);
            } else {
                ESP_LOGE(TAG, "Error MQTT tipo %d", ev->error_handle->error_type);
            }
        }
        break;
    default:
        break;
    }
}

static void stop_mqtt(void)
{
    if (s_mqtt) {
        esp_mqtt_client_stop(s_mqtt);
        esp_mqtt_client_destroy(s_mqtt);
        s_mqtt = NULL;
    }
    xSemaphoreTake(s_lock, portMAX_DELAY);
    s_st.mqtt_connected = false;
    xSemaphoreGive(s_lock);
}

static void start_mqtt(void)
{
    if (s_mqtt) {
        return;
    }
    load_aio_creds();
    xSemaphoreTake(s_lock, portMAX_DELAY);
    s_st.mqtt_configured = (s_aio_user[0] != '\0' && s_aio_key[0] != '\0');
    xSemaphoreGive(s_lock);
    if (!s_st.mqtt_configured) {
        ESP_LOGW(TAG, "Sin credenciales de Adafruit IO: MQTT desactivado. Configúralas por BLE");
        return;
    }

    esp_mqtt_client_config_t cfg = { 0 };
#if AIO_USE_TLS
    cfg.broker.address.uri = "mqtts://" AIO_HOST ":8883";
    cfg.broker.verification.crt_bundle_attach = esp_crt_bundle_attach;
#else
    cfg.broker.address.uri = "mqtt://" AIO_HOST ":1883";
#endif
    cfg.credentials.username = s_aio_user;
    cfg.credentials.authentication.password = s_aio_key;
    cfg.session.keepalive = 60;
    cfg.network.reconnect_timeout_ms = 10000;
    cfg.network.timeout_ms = 10000;
    cfg.buffer.size = 1024;
    cfg.task.stack_size = 6144;

    s_mqtt = esp_mqtt_client_init(&cfg);
    if (s_mqtt == NULL) {
        ESP_LOGE(TAG, "esp_mqtt_client_init falló");
        return;
    }
    esp_mqtt_client_register_event(s_mqtt, ESP_EVENT_ANY_ID, mqtt_event_handler, NULL);
    esp_err_t err = esp_mqtt_client_start(s_mqtt);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "esp_mqtt_client_start: %s", esp_err_to_name(err));
        esp_mqtt_client_destroy(s_mqtt);
        s_mqtt = NULL;
        return;
    }
    ESP_LOGI(TAG, "Conectando a Adafruit IO como \"%s\" (%s)", s_aio_user, AIO_USE_TLS ? "TLS 8883" : "1883");
}

static void on_mqtt_connected(void)
{
    char topic[128];
    for (int i = 0; i < CTL_COUNT; i++) {
        snprintf(topic, sizeof(topic), "%s/feeds/%s", s_aio_user, s_ctl_feeds[i]);
        if (esp_mqtt_client_subscribe(s_mqtt, topic, 1) < 0) {
            ESP_LOGW(TAG, "No se pudo suscribir a %s", topic);
        }
    }
    snprintf(topic, sizeof(topic), "%s/throttle", s_aio_user);
    esp_mqtt_client_subscribe(s_mqtt, topic, 0);
    snprintf(topic, sizeof(topic), "%s/errors", s_aio_user);
    esp_mqtt_client_subscribe(s_mqtt, topic, 0);

    /* Los feeds de control se tratan SOLO como eventos: NO se pide su último
     * valor (/get) al reconectar. Motivos:
     *  - control-bomba: se repetiría un riego viejo.
     *  - control-inyector / control-extractor: el toggle conserva el último ON/OFF;
     *    pedirlo volvería a poner el ventilador en MANUAL aunque ya hubiera
     *    regresado solo a AUTO tras manual_timeout_min.
     * El estado real del ESP32 no se pierde: vive en la tarea de control y se
     * publica en los feeds estado-* justo después de conectar. */

    /* Tras conectar se publica todo el estado y arranca la rotación de datos */
    s_state_pending = (1u << ST_COUNT) - 1;
    s_data_due = true;
}

/* Valor de un feed de estado */
static void state_value(int idx, const control_snapshot_t *d, char *out, size_t len)
{
    switch (idx) {
    case ST_PUMP: snprintf(out, len, "%s", d->on[ACT_PUMP] ? "ON" : "OFF"); break;
    case ST_INJ:  snprintf(out, len, "%s", d->on[ACT_INJECTOR] ? "ON" : "OFF"); break;
    case ST_EXT:  snprintf(out, len, "%s", d->on[ACT_EXTRACTOR] ? "ON" : "OFF"); break;
    default: out[0] = '\0'; break;
    }
}

/* Valor de un feed de datos; devuelve false si no hay dato válido */
static bool data_value(int idx, const control_snapshot_t *d, char *out, size_t len)
{
    switch (idx) {
    case DT_TEMP:
        if (!d->bme_ok) return false;
        snprintf(out, len, "%.1f", d->temp_c);
        return true;
    case DT_HUM:
        if (!d->hum_valid) return false;
        snprintf(out, len, "%.1f", d->hum_pct);
        return true;
    case DT_LIGHT:
        if (d->soil.light_pct < 0) return false;
        snprintf(out, len, "%d", d->soil.light_pct);
        return true;
    case DT_SOIL_AVG:
        if (d->soil.avg_pct < 0) return false;
        snprintf(out, len, "%d", d->soil.avg_pct);
        return true;
    default:
        return false;
    }
}

/* Detecta qué estados cambiaron respecto a lo último publicado */
static void check_state_changes(void)
{
    control_snapshot_t d;
    control_get_snapshot(&d);
    char v[128];
    for (int i = 0; i < ST_COUNT; i++) {
        state_value(i, &d, v, sizeof(v));
        if (strcmp(v, s_last_state[i]) != 0) {
            s_state_pending |= (1u << i);
        }
    }
}

static void publish_pending(int64_t now)
{
    control_snapshot_t d;
    control_get_snapshot(&d);
    char v[160];

    /* 1) Estados: prioridad alta, hasta el tope duro */
    for (int i = 0; i < ST_COUNT; i++) {
        if (!(s_state_pending & (1u << i))) continue;
        if (rate_count(now) >= AIO_RATE_HARD_LIMIT) {
            ESP_LOGW(TAG, "Límite de Adafruit IO alcanzado: estado %s pospuesto", s_state_feeds[i]);
            return;
        }
        state_value(i, &d, v, sizeof(v));
        if (mqtt_publish(s_state_feeds[i], NULL, v, 0, 1)) {
            s_state_pending &= ~(1u << i);
            strlcpy(s_last_state[i], v, sizeof(s_last_state[i]));
        } else {
            return;
        }
    }

    /* 2) Datos: UN feed por turno (rotación), solo por debajo del límite suave */
    if (!s_data_due) {
        return;
    }
    for (int tries = 0; tries < DT_COUNT; tries++) {
        const int i = s_data_next;
        if (!data_value(i, &d, v, sizeof(v))) {
            s_data_next = (s_data_next + 1) % DT_COUNT;   /* sin dato válido: se salta */
            continue;
        }
        if (rate_count(now) >= AIO_RATE_DATA_LIMIT) {
            if (!s_data_deferred_logged) {
                ESP_LOGW(TAG, "Cerca del límite de %d datos/min: %s pospuesto",
                         AIO_RATE_LIMIT_PER_MIN, s_data_feeds[i]);
                s_data_deferred_logged = true;
            }
            return;   /* se reintenta el MISMO feed en la siguiente vuelta */
        }
        if (mqtt_publish(s_data_feeds[i], NULL, v, 0, 1)) {
            s_data_next = (s_data_next + 1) % DT_COUNT;
            s_data_due = false;
            s_data_deferred_logged = false;
        }
        return;
    }
    s_data_due = false;   /* ningún feed tiene dato válido en este turno */
}

static void log_stats(int64_t now)
{
    net_status_t st;
    wifi_mqtt_get_status(&st);
    const float pct = st.mqtt_published ? (100.0f * st.mqtt_confirmed / st.mqtt_published) : 0.0f;
    ESP_LOGI(TAG, "MQTT estadísticas: publicados=%lu confirmados=%lu (%.1f %%) fallidos=%lu "
             "recibidos=%lu | ventana %d/%d por min",
             (unsigned long)st.mqtt_published, (unsigned long)st.mqtt_confirmed, pct,
             (unsigned long)st.mqtt_failed, (unsigned long)st.mqtt_received,
             rate_count(now), AIO_RATE_LIMIT_PER_MIN);
}

/* ======================================================================= */
/* Tarea net                                                               */
/* ======================================================================= */

static void net_task(void *arg)
{
    (void)arg;
    int64_t last_data = 0, last_state = 0, last_stats = esp_timer_get_time();

    for (;;) {
        uint32_t bits = 0;
        xTaskNotifyWait(0, UINT32_MAX, &bits, pdMS_TO_TICKS(500));
        const int64_t now = esp_timer_get_time();

        if (bits & NB_WIFI_RECONFIG) {
            do_wifi_reconfig();
        }
        if (bits & NB_WIFI_RETRY) {
            do_wifi_connect();
        }
        if (bits & NB_GOT_IP) {
            start_sntp_once();
            start_mqtt();
        }
        if (bits & NB_MQTT_RESTART) {
            stop_mqtt();
            status_changed();
            if (s_st.wifi_connected) {
                start_mqtt();
            } else {
                load_aio_creds();
                s_st.mqtt_configured = (s_aio_user[0] != '\0' && s_aio_key[0] != '\0');
            }
        }
        if ((bits & NB_MQTT_CONNECTED) && s_mqtt) {
            on_mqtt_connected();
            last_data = now;
            last_state = now;
        }
        if (bits & NB_STATE_CHANGED) {
            check_state_changes();
        }

        if (s_st.mqtt_connected) {
            if (now - last_state >= (int64_t)AIO_STATE_PERIOD_S * US_PER_S) {
                s_state_pending = (1u << ST_COUNT) - 1;
                last_state = now;
            }
            if (now - last_data >= (int64_t)AIO_DATA_PERIOD_MS * 1000) {
                s_data_due = true;   /* turno del siguiente feed de la rotación */
                last_data = now;
            }
            publish_pending(now);
        }

        if (now - last_stats >= (int64_t)AIO_STATS_PERIOD_S * US_PER_S) {
            last_stats = now;
            if (s_st.mqtt_configured) {
                log_stats(now);
            }
        }
    }
}

/* ======================================================================= */
/* API                                                                     */
/* ======================================================================= */

esp_err_t wifi_mqtt_set_wifi(const char *ssid, const char *pass)
{
    if (ssid == NULL || pass == NULL) {
        return ESP_ERR_INVALID_ARG;
    }
    const size_t ls = strlen(ssid), lp = strlen(pass);
    if (ls == 0 || ls > 32 || lp > 64 || (lp > 0 && lp < 8)) {
        return ESP_ERR_INVALID_ARG;
    }
    esp_err_t err = storage_set_wifi(ssid, pass);
    if (err == ESP_OK) {
        ESP_LOGI(TAG, "Nuevas credenciales Wi-Fi guardadas (\"%s\"), reconectando…", ssid);
        notify_task(NB_WIFI_RECONFIG);
    }
    return err;
}

esp_err_t wifi_mqtt_set_aio(const char *user, const char *key)
{
    if (user == NULL || key == NULL) {
        return ESP_ERR_INVALID_ARG;
    }
    const size_t lu = strlen(user), lk = strlen(key);
    if (lu == 0 || lu >= STORAGE_AIO_MAX || lk == 0 || lk >= STORAGE_AIO_MAX) {
        return ESP_ERR_INVALID_ARG;
    }
    esp_err_t err = storage_set_aio(user, key);
    if (err == ESP_OK) {
        ESP_LOGI(TAG, "Nuevas credenciales de Adafruit IO guardadas (usuario \"%s\"), reiniciando MQTT", user);
        notify_task(NB_MQTT_RESTART);
    }
    return err;
}

esp_err_t wifi_mqtt_init(void)
{
    s_lock = xSemaphoreCreateMutex();
    if (s_lock == NULL) {
        return ESP_ERR_NO_MEM;
    }

    esp_err_t err = esp_netif_init();
    if (err != ESP_OK) return err;
    err = esp_event_loop_create_default();
    if (err != ESP_OK && err != ESP_ERR_INVALID_STATE) return err;

    s_netif = esp_netif_create_default_wifi_sta();
    if (s_netif == NULL) return ESP_FAIL;
    esp_netif_set_hostname(s_netif, WIFI_HOSTNAME);

    wifi_init_config_t wcfg = WIFI_INIT_CONFIG_DEFAULT();
    if ((err = esp_wifi_init(&wcfg)) != ESP_OK) {
        ESP_LOGE(TAG, "esp_wifi_init: %s", esp_err_to_name(err));
        return err;
    }
    esp_event_handler_instance_register(WIFI_EVENT, ESP_EVENT_ANY_ID, wifi_event_handler, NULL, NULL);
    esp_event_handler_instance_register(IP_EVENT, IP_EVENT_STA_GOT_IP, wifi_event_handler, NULL, NULL);

    /* Las credenciales las maneja storage: el driver no guarda nada en flash */
    esp_wifi_set_storage(WIFI_STORAGE_RAM);
    if ((err = esp_wifi_set_mode(WIFI_MODE_STA)) != ESP_OK) return err;

    const esp_timer_create_args_t targs = { .callback = retry_timer_cb, .name = "wifi_retry" };
    if ((err = esp_timer_create(&targs, &s_retry_timer)) != ESP_OK) return err;

    if (xTaskCreatePinnedToCore(net_task, "net", 6144, NULL, 4, &s_task, 0) != pdPASS) {
        return ESP_ERR_NO_MEM;
    }

    apply_wifi_config();
    load_aio_creds();
    s_st.mqtt_configured = (s_aio_user[0] != '\0' && s_aio_key[0] != '\0');

    /* Con BLE activo el Wi-Fi debe usar modem-sleep (lo exige la coexistencia) */
    if ((err = esp_wifi_start()) != ESP_OK) {
        ESP_LOGE(TAG, "esp_wifi_start: %s", esp_err_to_name(err));
        return err;
    }
    control_register_change_cb(wifi_mqtt_notify_state_change);
    return ESP_OK;
}
