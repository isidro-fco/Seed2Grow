/*
 * storage.h - Persistencia en NVS (configuración y credenciales).
 */
#pragma once

#include <stdbool.h>
#include <stdint.h>
#include <stddef.h>
#include "esp_err.h"
#include "config.h"

/* Configuración modificable por BLE y guardada en NVS como blob */
typedef struct {
    uint32_t magic;                     /* versión de la estructura */
    uint8_t  soil_threshold_pct;        /* umbral de riego (%)               */
    uint32_t pump_max_ms;               /* duración máxima de un riego auto  */
    uint32_t pump_manual_max_s;         /* N máximo de "regar N segundos"    */
    uint32_t pump_min_interval_s;       /* espera mínima entre riegos        */
    float    ext_on_temp, ext_off_temp; /* extractor: temperatura            */
    float    ext_on_hum, ext_off_hum;   /* extractor: humedad ambiental      */
    float    inj_on_temp, inj_off_temp; /* inyector                          */
    float    safety_temp;               /* protección de ventiladores        */
    float    alarm_temp;                /* LED rojo parpadeando              */
    uint8_t  renew_enabled;             /* renovación de aire activada       */
    uint32_t renew_interval_min;
    uint32_t renew_duration_s;
    uint16_t light_on_min;              /* minutos desde medianoche          */
    uint16_t light_off_min;
    uint32_t manual_timeout_min;        /* MANUAL -> AUTO                    */
    uint16_t soil_dry[SOIL_SENSOR_COUNT];
    uint16_t soil_wet[SOIL_SENSOR_COUNT];
} s2g_config_t;

#define STORAGE_SSID_MAX   33   /* 32 + '\0' */
#define STORAGE_PASS_MAX   65   /* 64 + '\0' */
#define STORAGE_AIO_MAX    64

esp_err_t storage_init(void);
void      storage_config_defaults(s2g_config_t *cfg);
esp_err_t storage_load_config(s2g_config_t *cfg);
esp_err_t storage_save_config(const s2g_config_t *cfg);

esp_err_t storage_get_wifi(char *ssid, size_t ssid_len, char *pass, size_t pass_len);
esp_err_t storage_set_wifi(const char *ssid, const char *pass);
esp_err_t storage_get_aio(char *user, size_t user_len, char *key, size_t key_len);
esp_err_t storage_set_aio(const char *user, const char *key);
