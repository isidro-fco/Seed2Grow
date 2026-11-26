/*
 * storage.c - Persistencia en NVS.
 */
#include "storage.h"

#include <string.h>
#include "nvs_flash.h"
#include "nvs.h"
#include "esp_log.h"
/* secrets.h tiene las credenciales reales y no se sube a git. Si no existe
 * (por ejemplo, recién clonado el repositorio), se usa la plantilla vacía. */
#if __has_include("secrets.h")
#include "secrets.h"
#else
#include "secrets.example.h"
#endif

static const char *TAG = "storage";

#define NVS_NS          "seed2grow"
#define KEY_CFG         "cfg"
#define KEY_WIFI_SSID   "wifi_ssid"
#define KEY_WIFI_PASS   "wifi_pass"
#define KEY_AIO_USER    "aio_user"
#define KEY_AIO_KEY     "aio_key"
#define CFG_MAGIC       0x53324701u   /* 'S','2','G', versión 1 */

esp_err_t storage_init(void)
{
    esp_err_t err = nvs_flash_init();
    if (err == ESP_ERR_NVS_NO_FREE_PAGES || err == ESP_ERR_NVS_NEW_VERSION_FOUND) {
        ESP_LOGW(TAG, "NVS sin páginas libres o de versión nueva: se borra");
        err = nvs_flash_erase();
        if (err == ESP_OK) {
            err = nvs_flash_init();
        }
    }
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "No se pudo iniciar NVS: %s", esp_err_to_name(err));
    }
    return err;
}

void storage_config_defaults(s2g_config_t *cfg)
{
    memset(cfg, 0, sizeof(*cfg));
    cfg->magic               = CFG_MAGIC;
    cfg->soil_threshold_pct  = DEF_SOIL_THRESHOLD_PCT;
    cfg->pump_max_ms         = DEF_PUMP_MAX_MS;
    cfg->pump_manual_max_s   = DEF_PUMP_MANUAL_MAX_S;
    cfg->pump_min_interval_s = DEF_PUMP_MIN_INTERVAL_S;
    cfg->ext_on_temp         = DEF_EXT_ON_TEMP;
    cfg->ext_off_temp        = DEF_EXT_OFF_TEMP;
    cfg->ext_on_hum          = DEF_EXT_ON_HUM;
    cfg->ext_off_hum         = DEF_EXT_OFF_HUM;
    cfg->inj_on_temp         = DEF_INJ_ON_TEMP;
    cfg->inj_off_temp        = DEF_INJ_OFF_TEMP;
    cfg->safety_temp         = DEF_SAFETY_TEMP;
    cfg->alarm_temp          = DEF_ALARM_TEMP;
    cfg->renew_enabled       = DEF_RENEW_ENABLED;
    cfg->renew_interval_min  = DEF_RENEW_INTERVAL_MIN;
    cfg->renew_duration_s    = DEF_RENEW_DURATION_S;
    cfg->light_on_min        = DEF_LIGHT_ON_MIN;
    cfg->light_off_min       = DEF_LIGHT_OFF_MIN;
    cfg->manual_timeout_min  = DEF_MANUAL_TIMEOUT_MIN;
    for (int i = 0; i < SOIL_SENSOR_COUNT; i++) {
        cfg->soil_dry[i] = SOIL_DEFAULT_DRY;
        cfg->soil_wet[i] = SOIL_DEFAULT_WET;
    }
}

esp_err_t storage_load_config(s2g_config_t *cfg)
{
    storage_config_defaults(cfg);

    nvs_handle_t h;
    esp_err_t err = nvs_open(NVS_NS, NVS_READONLY, &h);
    if (err == ESP_ERR_NVS_NOT_FOUND) {
        ESP_LOGI(TAG, "Sin configuración guardada: se usan valores por defecto");
        return ESP_OK;
    }
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "nvs_open: %s", esp_err_to_name(err));
        return err;
    }

    s2g_config_t tmp;
    size_t len = sizeof(tmp);
    err = nvs_get_blob(h, KEY_CFG, &tmp, &len);
    nvs_close(h);

    if (err == ESP_ERR_NVS_NOT_FOUND) {
        ESP_LOGI(TAG, "Sin configuración guardada: se usan valores por defecto");
        return ESP_OK;
    }
    if (err != ESP_OK || len != sizeof(tmp) || tmp.magic != CFG_MAGIC) {
        ESP_LOGW(TAG, "Configuración en NVS inválida o de otra versión (%s): se usan valores por defecto",
                 esp_err_to_name(err));
        return ESP_OK;
    }
    *cfg = tmp;
    ESP_LOGI(TAG, "Configuración cargada desde NVS");
    return ESP_OK;
}

esp_err_t storage_save_config(const s2g_config_t *cfg)
{
    nvs_handle_t h;
    esp_err_t err = nvs_open(NVS_NS, NVS_READWRITE, &h);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "nvs_open: %s", esp_err_to_name(err));
        return err;
    }
    s2g_config_t tmp = *cfg;
    tmp.magic = CFG_MAGIC;
    err = nvs_set_blob(h, KEY_CFG, &tmp, sizeof(tmp));
    if (err == ESP_OK) {
        err = nvs_commit(h);
    }
    nvs_close(h);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "No se pudo guardar la configuración: %s", esp_err_to_name(err));
    } else {
        ESP_LOGI(TAG, "Configuración guardada en NVS");
    }
    return err;
}

/* Lee una cadena; si no existe deja la cadena vacía */
static esp_err_t get_str(nvs_handle_t h, const char *key, char *out, size_t out_len)
{
    size_t len = out_len;
    esp_err_t err = nvs_get_str(h, key, out, &len);
    if (err != ESP_OK) {
        out[0] = '\0';
    }
    return err;
}

static esp_err_t get_pair(const char *k1, char *v1, size_t l1, const char *k2, char *v2, size_t l2)
{
    v1[0] = '\0';
    v2[0] = '\0';
    nvs_handle_t h;
    esp_err_t err = nvs_open(NVS_NS, NVS_READONLY, &h);
    if (err != ESP_OK) {
        return err;
    }
    err = get_str(h, k1, v1, l1);
    get_str(h, k2, v2, l2);     /* el segundo puede no existir (p. ej. red abierta) */
    nvs_close(h);
    return err;
}

static esp_err_t set_pair(const char *k1, const char *v1, const char *k2, const char *v2)
{
    nvs_handle_t h;
    esp_err_t err = nvs_open(NVS_NS, NVS_READWRITE, &h);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "nvs_open: %s", esp_err_to_name(err));
        return err;
    }
    err = nvs_set_str(h, k1, v1);
    if (err == ESP_OK) {
        err = nvs_set_str(h, k2, v2);
    }
    if (err == ESP_OK) {
        err = nvs_commit(h);
    }
    nvs_close(h);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "No se pudo guardar %s/%s: %s", k1, k2, esp_err_to_name(err));
    }
    return err;
}

esp_err_t storage_get_wifi(char *ssid, size_t ssid_len, char *pass, size_t pass_len)
{
    return get_pair(KEY_WIFI_SSID, ssid, ssid_len, KEY_WIFI_PASS, pass, pass_len);
}

esp_err_t storage_set_wifi(const char *ssid, const char *pass)
{
    return set_pair(KEY_WIFI_SSID, ssid, KEY_WIFI_PASS, pass);
}

esp_err_t storage_get_aio(char *user, size_t user_len, char *key, size_t key_len)
{
    /* Las credenciales guardadas por BLE (NVS) tienen prioridad; si no hay,
     * se usan las de secrets.h */
    esp_err_t err = get_pair(KEY_AIO_USER, user, user_len, KEY_AIO_KEY, key, key_len);
    if (user[0] == '\0' || key[0] == '\0') {
        strlcpy(user, AIO_DEFAULT_USER, user_len);
        strlcpy(key, AIO_DEFAULT_KEY, key_len);
        err = (user[0] && key[0]) ? ESP_OK : ESP_ERR_NOT_FOUND;
    }
    return err;
}

esp_err_t storage_set_aio(const char *user, const char *key)
{
    return set_pair(KEY_AIO_USER, user, KEY_AIO_KEY, key);
}
