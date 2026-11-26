/*
 * bme280.h - Driver mínimo del BME280 / BMP280 por I2C (driver/i2c_master.h).
 * Compensación entera oficial del datasheet de Bosch.
 */
#pragma once

#include <stdbool.h>
#include <stdint.h>
#include "esp_err.h"
#include "driver/i2c_master.h"

typedef struct {
    float temperature_c;
    float humidity_pct;     /* solo válida si humidity_valid */
    float pressure_hpa;
    bool  humidity_valid;   /* false si el chip es BMP280 */
} bme280_data_t;

/* Agrega el dispositivo al bus y lo inicializa */
esp_err_t bme280_init(i2c_master_bus_handle_t bus, uint8_t addr);
/* Reintenta la inicialización (por si el sensor se desconectó) */
esp_err_t bme280_reinit(void);
esp_err_t bme280_read(bme280_data_t *out);
bool      bme280_is_ready(void);
bool      bme280_has_humidity(void);
