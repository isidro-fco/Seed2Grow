/*
 * bme280.c - Driver BME280 / BMP280 (I2C, API nueva i2c_master).
 */
#include "bme280.h"

#include <string.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "esp_log.h"
#include "config.h"

static const char *TAG = "bme280";

/* Registros */
#define REG_CALIB_00    0x88    /* 0x88..0xA1 (26 bytes) */
#define REG_CHIP_ID     0xD0
#define REG_RESET       0xE0
#define REG_CALIB_26    0xE1    /* 0xE1..0xE7 (7 bytes)  */
#define REG_CTRL_HUM    0xF2
#define REG_STATUS      0xF3
#define REG_CTRL_MEAS   0xF4
#define REG_CONFIG      0xF5
#define REG_DATA        0xF7    /* 0xF7..0xFE            */

#define CHIP_ID_BME280  0x60
#define CHIP_ID_BMP280  0x58
#define RESET_CMD       0xB6

/* Coeficientes de calibración (nombres del datasheet) */
static struct {
    uint16_t T1; int16_t T2, T3;
    uint16_t P1; int16_t P2, P3, P4, P5, P6, P7, P8, P9;
    uint8_t  H1; int16_t H2; uint8_t H3; int16_t H4, H5; int8_t H6;
} s_cal;

static i2c_master_dev_handle_t s_dev;
static bool    s_ready;
static bool    s_is_bme;
static int32_t s_t_fine;

static esp_err_t rd(uint8_t reg, uint8_t *buf, size_t len)
{
    return i2c_master_transmit_receive(s_dev, &reg, 1, buf, len, I2C_TIMEOUT_MS);
}

static esp_err_t wr(uint8_t reg, uint8_t val)
{
    const uint8_t b[2] = { reg, val };
    return i2c_master_transmit(s_dev, b, sizeof(b), I2C_TIMEOUT_MS);
}

/* ---------------- Compensación oficial (datasheet BME280, sección 4.2.3) ---------------- */

/* Temperatura en centésimas de °C. Actualiza t_fine. */
static int32_t compensate_T(int32_t adc_T)
{
    int32_t var1, var2;
    var1 = ((((adc_T >> 3) - ((int32_t)s_cal.T1 << 1))) * ((int32_t)s_cal.T2)) >> 11;
    var2 = (((((adc_T >> 4) - ((int32_t)s_cal.T1)) * ((adc_T >> 4) - ((int32_t)s_cal.T1))) >> 12) *
            ((int32_t)s_cal.T3)) >> 14;
    s_t_fine = var1 + var2;
    return (s_t_fine * 5 + 128) >> 8;
}

/* Presión en Pa con formato Q24.8 (dividir entre 256) */
static uint32_t compensate_P(int32_t adc_P)
{
    int64_t var1, var2, p;
    var1 = ((int64_t)s_t_fine) - 128000;
    var2 = var1 * var1 * (int64_t)s_cal.P6;
    var2 = var2 + ((var1 * (int64_t)s_cal.P5) << 17);
    var2 = var2 + (((int64_t)s_cal.P4) << 35);
    var1 = ((var1 * var1 * (int64_t)s_cal.P3) >> 8) + ((var1 * (int64_t)s_cal.P2) << 12);
    var1 = (((((int64_t)1) << 47) + var1)) * ((int64_t)s_cal.P1) >> 33;
    if (var1 == 0) {
        return 0;   /* evita división entre cero */
    }
    p = 1048576 - adc_P;
    p = (((p << 31) - var2) * 3125) / var1;
    var1 = (((int64_t)s_cal.P9) * (p >> 13) * (p >> 13)) >> 25;
    var2 = (((int64_t)s_cal.P8) * p) >> 19;
    p = ((p + var1 + var2) >> 8) + (((int64_t)s_cal.P7) << 4);
    return (uint32_t)p;
}

/* Humedad relativa en formato Q22.10 (dividir entre 1024) */
static uint32_t compensate_H(int32_t adc_H)
{
    int32_t v = (s_t_fine - ((int32_t)76800));
    v = (((((adc_H << 14) - (((int32_t)s_cal.H4) << 20) - (((int32_t)s_cal.H5) * v)) +
           ((int32_t)16384)) >> 15) *
         (((((((v * ((int32_t)s_cal.H6)) >> 10) *
              (((v * ((int32_t)s_cal.H3)) >> 11) + ((int32_t)32768))) >> 10) +
            ((int32_t)2097152)) * ((int32_t)s_cal.H2) + 8192) >> 14));
    v = (v - (((((v >> 15) * (v >> 15)) >> 7) * ((int32_t)s_cal.H1)) >> 4));
    v = (v < 0) ? 0 : v;
    v = (v > 419430400) ? 419430400 : v;
    return (uint32_t)(v >> 12);
}

/* ---------------------------------------------------------------------------------------- */

static esp_err_t read_calibration(void)
{
    uint8_t b[26];
    esp_err_t err = rd(REG_CALIB_00, b, sizeof(b));
    if (err != ESP_OK) {
        return err;
    }
    s_cal.T1 = (uint16_t)(b[1] << 8 | b[0]);
    s_cal.T2 = (int16_t)(b[3] << 8 | b[2]);
    s_cal.T3 = (int16_t)(b[5] << 8 | b[4]);
    s_cal.P1 = (uint16_t)(b[7] << 8 | b[6]);
    s_cal.P2 = (int16_t)(b[9] << 8 | b[8]);
    s_cal.P3 = (int16_t)(b[11] << 8 | b[10]);
    s_cal.P4 = (int16_t)(b[13] << 8 | b[12]);
    s_cal.P5 = (int16_t)(b[15] << 8 | b[14]);
    s_cal.P6 = (int16_t)(b[17] << 8 | b[16]);
    s_cal.P7 = (int16_t)(b[19] << 8 | b[18]);
    s_cal.P8 = (int16_t)(b[21] << 8 | b[20]);
    s_cal.P9 = (int16_t)(b[23] << 8 | b[22]);
    s_cal.H1 = b[25];   /* 0xA1 */

    if (s_is_bme) {
        uint8_t h[7];
        err = rd(REG_CALIB_26, h, sizeof(h));
        if (err != ESP_OK) {
            return err;
        }
        s_cal.H2 = (int16_t)(h[1] << 8 | h[0]);
        s_cal.H3 = h[2];
        s_cal.H4 = (int16_t)(((int16_t)(int8_t)h[3] * 16) | (h[4] & 0x0F));
        s_cal.H5 = (int16_t)(((int16_t)(int8_t)h[5] * 16) | (h[4] >> 4));
        s_cal.H6 = (int8_t)h[6];
    }
    return ESP_OK;
}

esp_err_t bme280_reinit(void)
{
    s_ready = false;
    if (s_dev == NULL) {
        return ESP_ERR_INVALID_STATE;
    }

    uint8_t id = 0;
    esp_err_t err = rd(REG_CHIP_ID, &id, 1);
    if (err != ESP_OK) {
        ESP_LOGW(TAG, "El sensor no responde en 0x%02X: %s", BME280_I2C_ADDR, esp_err_to_name(err));
        return err;
    }
    if (id == CHIP_ID_BME280) {
        s_is_bme = true;
        ESP_LOGI(TAG, "BME280 detectado (chip ID 0x%02X)", id);
    } else if (id == CHIP_ID_BMP280) {
        s_is_bme = false;
        ESP_LOGW(TAG, "Chip ID 0x58: es un BMP280, NO mide humedad. La humedad se reporta como no disponible");
    } else {
        ESP_LOGE(TAG, "Chip ID desconocido 0x%02X (se esperaba 0x60)", id);
        return ESP_ERR_NOT_FOUND;
    }

    /* Reset por software y espera a que copie la NVM */
    if ((err = wr(REG_RESET, RESET_CMD)) != ESP_OK) {
        return err;
    }
    vTaskDelay(pdMS_TO_TICKS(5));
    for (int i = 0; i < 20; i++) {
        uint8_t st = 0;
        if (rd(REG_STATUS, &st, 1) == ESP_OK && (st & 0x01) == 0) {
            break;
        }
        vTaskDelay(pdMS_TO_TICKS(2));
    }

    if ((err = read_calibration()) != ESP_OK) {
        ESP_LOGE(TAG, "No se pudo leer la calibración: %s", esp_err_to_name(err));
        return err;
    }

    /* Sobremuestreo x1 en todo, filtro x4, modo normal con standby de 1000 ms.
     * ctrl_hum debe escribirse ANTES de ctrl_meas para que tenga efecto. */
    if (s_is_bme && (err = wr(REG_CTRL_HUM, 0x01)) != ESP_OK) {
        return err;
    }
    if ((err = wr(REG_CONFIG, (5 << 5) | (2 << 2))) != ESP_OK) {
        return err;
    }
    if ((err = wr(REG_CTRL_MEAS, (1 << 5) | (1 << 2) | 0x03)) != ESP_OK) {
        return err;
    }
    vTaskDelay(pdMS_TO_TICKS(15));   /* primera conversión */
    s_ready = true;
    return ESP_OK;
}

esp_err_t bme280_init(i2c_master_bus_handle_t bus, uint8_t addr)
{
    if (s_dev == NULL) {
        const i2c_device_config_t dcfg = {
            .dev_addr_length = I2C_ADDR_BIT_LEN_7,
            .device_address  = addr,
            .scl_speed_hz    = I2C_FREQ_HZ,
        };
        esp_err_t err = i2c_master_bus_add_device(bus, &dcfg, &s_dev);
        if (err != ESP_OK) {
            ESP_LOGE(TAG, "i2c_master_bus_add_device: %s", esp_err_to_name(err));
            return err;
        }
    }
    return bme280_reinit();
}

esp_err_t bme280_read(bme280_data_t *out)
{
    if (!s_ready) {
        return ESP_ERR_INVALID_STATE;
    }
    uint8_t d[8] = { 0 };
    esp_err_t err = rd(REG_DATA, d, s_is_bme ? 8 : 6);
    if (err != ESP_OK) {
        s_ready = false;
        ESP_LOGW(TAG, "Error de lectura: %s", esp_err_to_name(err));
        return err;
    }

    const int32_t adc_P = ((int32_t)d[0] << 12) | ((int32_t)d[1] << 4) | (d[2] >> 4);
    const int32_t adc_T = ((int32_t)d[3] << 12) | ((int32_t)d[4] << 4) | (d[5] >> 4);
    const int32_t adc_H = ((int32_t)d[6] << 8) | d[7];

    if (adc_T == 0x80000) {
        return ESP_ERR_INVALID_RESPONSE;   /* aún no hay medición válida */
    }

    const int32_t  t = compensate_T(adc_T);
    const uint32_t p = compensate_P(adc_P);

    out->temperature_c = t / 100.0f;
    out->pressure_hpa  = (p / 256.0f) / 100.0f;
    out->humidity_valid = false;
    out->humidity_pct  = 0;
    if (s_is_bme && adc_H != 0x8000) {
        out->humidity_pct   = compensate_H(adc_H) / 1024.0f;
        out->humidity_valid = true;
    }

    /* Validación de rango del sensor */
    if (out->temperature_c < -40.0f || out->temperature_c > 85.0f || p == 0) {
        return ESP_ERR_INVALID_RESPONSE;
    }
    return ESP_OK;
}

bool bme280_is_ready(void)
{
    return s_ready;
}

bool bme280_has_humidity(void)
{
    return s_is_bme;
}
