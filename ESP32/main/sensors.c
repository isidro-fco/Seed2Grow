/*
 * sensors.c - ADC1 oneshot (esp_adc/adc_oneshot.h).
 */
#include "sensors.h"

#include <string.h>
#include "esp_adc/adc_oneshot.h"
#include "esp_log.h"

static const char *TAG = "sensors";

static adc_oneshot_unit_handle_t s_adc;
static const adc_channel_t s_soil_ch[SOIL_SENSOR_COUNT] = SOIL_ADC_CHANNELS;
static uint8_t s_stuck_cnt[SOIL_SENSOR_COUNT];
static bool    s_disconnected[SOIL_SENSOR_COUNT];

static inline bool soil_enabled(int i)
{
    return (SOIL_SENSOR_ENABLED_MASK >> i) & 1;
}

esp_err_t sensors_init(void)
{
    const adc_oneshot_unit_init_cfg_t ucfg = {
        .unit_id  = ADC_UNIT_1,
        .ulp_mode = ADC_ULP_MODE_DISABLE,
    };
    esp_err_t err = adc_oneshot_new_unit(&ucfg, &s_adc);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "adc_oneshot_new_unit: %s", esp_err_to_name(err));
        return err;
    }
    const adc_oneshot_chan_cfg_t ccfg = {
        .atten    = ADC_ATTENUATION,
        .bitwidth = ADC_BITWIDTH_12,
    };
    for (int i = 0; i < SOIL_SENSOR_COUNT; i++) {
        err = adc_oneshot_config_channel(s_adc, s_soil_ch[i], &ccfg);
        if (err != ESP_OK) {
            ESP_LOGE(TAG, "Canal de suelo #%d: %s", i + 1, esp_err_to_name(err));
            return err;
        }
    }
    err = adc_oneshot_config_channel(s_adc, LIGHT_ADC_CHANNEL, &ccfg);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "Canal de luz: %s", esp_err_to_name(err));
        return err;
    }
    ESP_LOGI(TAG, "ADC1 listo (atenuación 12 dB, %d muestras por lectura)", ADC_SAMPLES);
    return ESP_OK;
}

/* Promedio de n lecturas; -1 si falla */
static int read_avg(adc_channel_t ch, int n)
{
    int32_t sum = 0;
    for (int i = 0; i < n; i++) {
        int v = 0;
        esp_err_t err = adc_oneshot_read(s_adc, ch, &v);
        if (err != ESP_OK) {
            ESP_LOGW(TAG, "adc_oneshot_read(ch %d): %s", ch, esp_err_to_name(err));
            return -1;
        }
        sum += v;
    }
    return (int)((sum + n / 2) / n);
}

/* FC-28: más voltaje = más seco. Convierte con la calibración del sensor */
static int soil_to_pct(int raw, uint16_t dry, uint16_t wet)
{
    if (dry <= wet) {
        return -1;
    }
    int pct = (int)(((int32_t)(dry - raw) * 100 + (dry - wet) / 2) / (dry - wet));
    if (pct < 0) {
        pct = 0;
    }
    if (pct > 100) {
        pct = 100;
    }
    return pct;
}

esp_err_t sensors_read(const uint16_t dry[SOIL_SENSOR_COUNT],
                       const uint16_t wet[SOIL_SENSOR_COUNT],
                       soil_light_data_t *out)
{
    memset(out, 0, sizeof(*out));
    int sum = 0;
    int n = 0;
    esp_err_t result = ESP_OK;

    for (int i = 0; i < SOIL_SENSOR_COUNT; i++) {
        out->enabled[i] = soil_enabled(i);
        out->raw[i] = -1;
        out->pct[i] = -1;
        if (!out->enabled[i]) {
            continue;
        }
        const int raw = read_avg(s_soil_ch[i], ADC_SAMPLES);
        out->raw[i] = raw;
        if (raw < 0) {
            result = ESP_FAIL;
            continue;
        }

        /* Lectura pegada a un extremo: se excluye del promedio de inmediato y,
         * si se mantiene SOIL_STUCK_CYCLES ciclos, se marca "desconectado". */
        const bool stuck = (raw <= SOIL_STUCK_LOW_RAW) || (raw >= SOIL_STUCK_HIGH_RAW);
        if (stuck) {
            if (s_stuck_cnt[i] < SOIL_STUCK_CYCLES) {
                s_stuck_cnt[i]++;
            }
        } else {
            s_stuck_cnt[i] = 0;
        }
        const bool disc = (s_stuck_cnt[i] >= SOIL_STUCK_CYCLES);
        if (disc != s_disconnected[i]) {
            s_disconnected[i] = disc;
            if (disc) {
                ESP_LOGW(TAG, "Sensor de suelo #%d DESCONECTADO (lectura cruda %d constante)", i + 1, raw);
            } else {
                ESP_LOGI(TAG, "Sensor de suelo #%d reconectado (lectura cruda %d)", i + 1, raw);
            }
        }
        out->disconnected[i] = disc;
        out->valid[i] = !stuck;
        if (out->valid[i]) {
            out->pct[i] = soil_to_pct(raw, dry[i], wet[i]);
            if (out->pct[i] < 0) {
                out->valid[i] = false;   /* calibración inválida */
            } else {
                sum += out->pct[i];
                n++;
            }
        }
    }
    out->valid_count = n;
    out->avg_pct = (n > 0) ? (sum + n / 2) / n : -1;

    /* Fotorresistencia: menos voltaje = más luz -> se invierte */
    out->light_raw = read_avg(LIGHT_ADC_CHANNEL, ADC_SAMPLES);
    if (out->light_raw >= 0) {
        out->light_pct = 100 - (out->light_raw * 100 + ADC_MAX_RAW / 2) / ADC_MAX_RAW;
    } else {
        out->light_pct = -1;
        result = ESP_FAIL;
    }
    return result;
}

esp_err_t sensors_read_soil_raw(int raw[SOIL_SENSOR_COUNT], int samples)
{
    esp_err_t result = ESP_OK;
    for (int i = 0; i < SOIL_SENSOR_COUNT; i++) {
        raw[i] = soil_enabled(i) ? read_avg(s_soil_ch[i], samples) : -1;
        if (soil_enabled(i) && raw[i] < 0) {
            result = ESP_FAIL;
        }
    }
    return result;
}
