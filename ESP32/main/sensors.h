/*
 * sensors.h - Sensores analógicos por ADC1: 5 x FC-28 (humedad de suelo)
 * y módulo de fotorresistencia.
 */
#pragma once

#include <stdbool.h>
#include <stdint.h>
#include "esp_err.h"
#include "config.h"

typedef struct {
    int  raw[SOIL_SENSOR_COUNT];          /* promedio crudo (0..4095), -1 si no se leyó */
    int  pct[SOIL_SENSOR_COUNT];          /* % de humedad, -1 si no es válido          */
    bool valid[SOIL_SENSOR_COUNT];        /* entra al promedio                          */
    bool disconnected[SOIL_SENSOR_COUNT]; /* pegado a 0/4095 durante varios ciclos      */
    bool enabled[SOIL_SENSOR_COUNT];      /* instalado (SOIL_SENSOR_ENABLED_MASK)       */
    int  avg_pct;                         /* promedio de los válidos, -1 si ninguno     */
    int  valid_count;
    int  light_raw;
    int  light_pct;                       /* 0 = oscuro, 100 = mucha luz, -1 = error    */
} soil_light_data_t;

esp_err_t sensors_init(void);
/* Lee todo (ADC_SAMPLES por sensor) aplicando la calibración dada */
esp_err_t sensors_read(const uint16_t dry[SOIL_SENSOR_COUNT],
                       const uint16_t wet[SOIL_SENSOR_COUNT],
                       soil_light_data_t *out);
/* Lectura cruda para calibración (más muestras) */
esp_err_t sensors_read_soil_raw(int raw[SOIL_SENSOR_COUNT], int samples);
