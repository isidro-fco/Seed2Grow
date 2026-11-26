/*
 * control.h - Modos AUTO/MANUAL, lógica automática y punto ÚNICO de entrada
 * de órdenes (BLE y Adafruit IO usan control_submit()).
 */
#pragma once

#include <stdbool.h>
#include <stdint.h>
#include <stddef.h>
#include "esp_err.h"
#include "sensors.h"
#include "storage.h"

typedef enum {
    ACT_PUMP = 0,
    ACT_INJECTOR,
    ACT_EXTRACTOR,
    ACT_COUNT,
    ACT_ALL = 0x7F,          /* "todos" (solo para la acción AUTO) */
} actuator_t;

typedef enum {
    MODE_AUTO = 0,
    MODE_MANUAL,
} act_mode_t;

typedef enum {
    CMD_SRC_BLE = 0,
    CMD_SRC_MQTT,
    CMD_SRC_INTERNAL,
} cmd_source_t;

typedef enum {
    CMD_ON = 0,              /* ventiladores: encender en manual         */
    CMD_OFF,                 /* ventiladores: apagar en manual; bomba: detener y pasar a manual */
    CMD_AUTO,                /* regresar a automático                    */
    CMD_WATER,               /* bomba: regar N segundos                  */
    CMD_CAL_DRY,             /* guardar lectura actual como "seco"       */
    CMD_CAL_WET,             /* guardar lectura actual como "mojado"     */
} cmd_action_t;

typedef struct {
    cmd_source_t source;
    actuator_t   actuator;
    cmd_action_t action;
    uint32_t     seconds;    /* solo CMD_WATER */
} control_cmd_t;

/* Copia consistente del estado para pantalla, MQTT y BLE */
typedef struct {
    /* Ambiente */
    bool  bme_ok;
    bool  hum_valid;
    float temp_c;
    float hum_pct;
    float press_hpa;
    /* Suelo y luz */
    soil_light_data_t soil;
    /* Actuadores */
    bool       on[ACT_COUNT];
    act_mode_t mode[ACT_COUNT];
    /* Estados de la lógica */
    bool     watering;
    uint32_t watering_left_ms;
    bool     safety_active;      /* T >= temperatura de protección */
    bool     renew_active;       /* renovación de aire en curso    */
    bool     grow_period;        /* dentro del horario de luz      */
    bool     time_synced;
    bool     sensor_error;
    bool     temp_alarm;
    int32_t  minutes_since_irrigation;   /* -1 = nunca */
    uint32_t irrigation_count;
} control_snapshot_t;

typedef void (*control_change_cb_t)(void);

esp_err_t control_init(void);
esp_err_t control_start(void);

/* Punto ÚNICO de entrada de órdenes (BLE y MQTT). Valida y encola.
 * Si devuelve error, 'err' contiene el motivo en texto. */
esp_err_t control_submit(const control_cmd_t *cmd, char *err, size_t err_len);

/* Utilidades de interpretación compartidas por BLE y MQTT */
bool control_parse_actuator(const char *s, actuator_t *out);
bool control_parse_action(const char *s, cmd_action_t *out);

void control_get_snapshot(control_snapshot_t *out);
void control_get_config(s2g_config_t *out);

/* JSON de configuración (lectura/escritura parcial) */
int       control_config_to_json(char *buf, size_t len);
esp_err_t control_config_from_json(const char *json, char *err, size_t err_len);

/* JSON con todas las lecturas y estados (característica BLE "datos") */
int control_data_to_json(char *buf, size_t len);

/* Se llama (desde la tarea de control) cada vez que cambia un actuador o un modo.
 * Los callbacks deben ser rápidos (solo notificar a su tarea). */
esp_err_t control_register_change_cb(control_change_cb_t cb);

const char *control_actuator_name(actuator_t a);
const char *control_mode_name(act_mode_t m);
