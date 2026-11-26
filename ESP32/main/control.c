/*
 * control.c - Tarea de control: lee sensores cada 2 s, aplica la lógica
 * automática, atiende la cola de órdenes (BLE / MQTT) y maneja los modos.
 *
 * Reglas de seguridad que se aplican SIEMPRE, venga de donde venga la orden:
 *  - La bomba nunca queda encendida indefinidamente: todo riego tiene un
 *    tiempo límite y además hay un esp_timer de respaldo que la apaga.
 *  - Con T >= temperatura de protección (38 °C) los dos ventiladores se
 *    encienden aunque estén en MANUAL apagado.
 *  - Un actuador en MANUAL regresa solo a AUTO tras manual_timeout_min.
 */
#include "control.h"

#include <string.h>
#include <strings.h>
#include <stdarg.h>
#include <stdio.h>
#include <math.h>
#include <time.h>
#include <sys/time.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "freertos/queue.h"
#include "freertos/semphr.h"
#include "esp_timer.h"
#include "esp_log.h"
#include "cJSON.h"

#include "config.h"
#include "relays.h"
#include "bme280.h"
#include "rgb.h"
#include "wifi_mqtt.h"

static const char *TAG = "control";

#define CONTROL_QUEUE_LEN   10
#define MAX_CHANGE_CBS      4
#define US_PER_MS           1000LL
#define US_PER_S            1000000LL
#define BME_RETRY_CYCLES    10      /* reintenta el BME280 cada 20 s */

/* Estado interno de cada actuador */
typedef struct {
    bool       on;
    act_mode_t mode;
    int64_t    manual_since_us;
    bool       manual_on;        /* estado pedido en MANUAL (ventiladores) */
} act_state_t;

/* Todo el estado compartido, protegido por s_mutex */
static struct {
    s2g_config_t cfg;
    act_state_t  act[ACT_COUNT];

    /* Lecturas */
    bool  bme_ok, hum_valid;
    float temp_c, hum_pct, press_hpa;
    soil_light_data_t soil;
    bool  have_readings;

    /* Bomba */
    int64_t  pump_end_us;
    int64_t  pump_start_us;
    bool     pump_restore_auto;   /* volver a AUTO al terminar un riego manual */
    int64_t  last_irrigation_end_us;   /* 0 = nunca */
    uint32_t irrigation_count;

    /* Ventiladores */
    bool    ext_auto_on, inj_auto_on;     /* histéresis */
    bool    safety_active;
    bool    renew_active;
    int64_t renew_end_us;
    int64_t last_renew_us;

    /* Luz */
    bool    time_synced;
    bool    grow_period;
    int64_t grow_start_us;
    int64_t grow_purple_ms;

    bool sensor_error;
    bool temp_alarm;
    uint32_t cycles;
} s;

static SemaphoreHandle_t   s_mutex;
static QueueHandle_t       s_queue;
static esp_timer_handle_t  s_pump_watchdog;
static control_change_cb_t s_cbs[MAX_CHANGE_CBS];
static int                 s_cb_count;
static bool                s_changed;    /* solo lo usa la tarea de control */

static inline void lock(void)   { xSemaphoreTake(s_mutex, portMAX_DELAY); }
static inline void unlock(void) { xSemaphoreGive(s_mutex); }
static inline int64_t now_us(void) { return esp_timer_get_time(); }

/* ======================================================================= */
/* Utilidades                                                              */
/* ======================================================================= */

const char *control_actuator_name(actuator_t a)
{
    switch (a) {
    case ACT_PUMP:      return "bomba";
    case ACT_INJECTOR:  return "inyector";
    case ACT_EXTRACTOR: return "extractor";
    case ACT_ALL:       return "todos";
    default:            return "?";
    }
}

const char *control_mode_name(act_mode_t m)
{
    return (m == MODE_MANUAL) ? "MANUAL" : "AUTO";
}

static const char *source_name(cmd_source_t src)
{
    switch (src) {
    case CMD_SRC_BLE:  return "BLE";
    case CMD_SRC_MQTT: return "Adafruit IO";
    default:           return "interno";
    }
}

bool control_parse_actuator(const char *str, actuator_t *out)
{
    if (str == NULL) return false;
    if (strcasecmp(str, "bomba") == 0)     { *out = ACT_PUMP;      return true; }
    if (strcasecmp(str, "inyector") == 0)  { *out = ACT_INJECTOR;  return true; }
    if (strcasecmp(str, "extractor") == 0) { *out = ACT_EXTRACTOR; return true; }
    if (strcasecmp(str, "todos") == 0)     { *out = ACT_ALL;       return true; }
    return false;
}

bool control_parse_action(const char *str, cmd_action_t *out)
{
    if (str == NULL) return false;
    if (strcasecmp(str, "on") == 0 || strcmp(str, "1") == 0)  { *out = CMD_ON;    return true; }
    if (strcasecmp(str, "off") == 0 || strcmp(str, "0") == 0) { *out = CMD_OFF;   return true; }
    if (strcasecmp(str, "auto") == 0)                          { *out = CMD_AUTO;  return true; }
    if (strcasecmp(str, "regar") == 0)                         { *out = CMD_WATER; return true; }
    return false;
}

static void set_err(char *err, size_t len, const char *msg)
{
    if (err && len) {
        snprintf(err, len, "%s", msg);
    }
}

/* Avisa a pantalla, MQTT y BLE (se llama SIN tener el mutex) */
static void fire_change_callbacks(void)
{
    for (int i = 0; i < s_cb_count; i++) {
        if (s_cbs[i]) {
            s_cbs[i]();
        }
    }
}

esp_err_t control_register_change_cb(control_change_cb_t cb)
{
    if (s_cb_count >= MAX_CHANGE_CBS) {
        return ESP_ERR_NO_MEM;
    }
    s_cbs[s_cb_count++] = cb;
    return ESP_OK;
}

/* ======================================================================= */
/* Bomba                                                                   */
/* ======================================================================= */

/* Respaldo: si por cualquier motivo la tarea de control no apaga la bomba
 * a tiempo, este timer la apaga directamente. */
static void pump_watchdog_cb(void *arg)
{
    (void)arg;
    if (relays_get(RELAY_PUMP)) {
        relays_set(RELAY_PUMP, false);
        ESP_LOGE(TAG, "WATCHDOG: bomba apagada por el timer de respaldo");
    }
}

/* Requiere mutex */
static void pump_start_locked(uint32_t ms, const char *why)
{
    if (ms > PUMP_HARD_LIMIT_MS) {
        ms = PUMP_HARD_LIMIT_MS;
    }
    const int64_t t = now_us();
    s.act[ACT_PUMP].on = true;
    s.pump_start_us = t;
    s.pump_end_us = t + (int64_t)ms * US_PER_MS;
    esp_timer_stop(s_pump_watchdog);   /* puede no estar activo: se ignora el error */
    esp_timer_start_once(s_pump_watchdog, ((uint64_t)ms + PUMP_WATCHDOG_MARGIN_MS) * 1000ULL);
    s_changed = true;
    ESP_LOGI(TAG, "RIEGO iniciado: %lu ms (%s), suelo prom = %d %%",
             (unsigned long)ms, why, s.soil.avg_pct);
}

/* Requiere mutex */
static void pump_stop_locked(const char *why)
{
    if (!s.act[ACT_PUMP].on) {
        return;
    }
    const int64_t t = now_us();
    s.act[ACT_PUMP].on = false;
    s.last_irrigation_end_us = t;
    s.irrigation_count++;
    esp_timer_stop(s_pump_watchdog);
    ESP_LOGI(TAG, "RIEGO terminado (%s): duró %lld ms, riegos totales = %lu",
             why, (long long)((t - s.pump_start_us) / US_PER_MS), (unsigned long)s.irrigation_count);
    if (s.pump_restore_auto) {
        s.pump_restore_auto = false;
        s.act[ACT_PUMP].mode = MODE_AUTO;
        ESP_LOGI(TAG, "Bomba regresa a modo AUTO tras el riego manual");
    }
    s_changed = true;
}

/* ======================================================================= */
/* Ventiladores                                                            */
/* ======================================================================= */

static void set_fan_locked(actuator_t a, bool on, const char *why)
{
    if (s.act[a].on != on) {
        s.act[a].on = on;
        s_changed = true;
        ESP_LOGI(TAG, "%s %s (%s, modo %s)", control_actuator_name(a), on ? "ENCENDIDO" : "APAGADO",
                 why, control_mode_name(s.act[a].mode));
    }
}

/* Calcula el estado deseado de inyector y extractor. Requiere mutex. */
static void evaluate_fans_locked(int64_t t)
{
    const s2g_config_t *c = &s.cfg;

    /* --- Histéresis de la lógica automática --- */
    if (s.bme_ok) {
        const float temp = s.temp_c;
        const bool  hv   = s.hum_valid;
        const float hum  = s.hum_pct;

        if (!s.ext_auto_on) {
            if (temp >= c->ext_on_temp || (hv && hum >= c->ext_on_hum)) {
                s.ext_auto_on = true;
            }
        } else if (temp < c->ext_off_temp && (!hv || hum < c->ext_off_hum)) {
            s.ext_auto_on = false;
        }

        if (!s.inj_auto_on) {
            if (temp >= c->inj_on_temp) {
                s.inj_auto_on = true;
            }
        } else if (temp < c->inj_off_temp) {
            s.inj_auto_on = false;
        }

        /* --- Protección por temperatura (todos los modos) --- */
        if (!s.safety_active && temp >= c->safety_temp) {
            s.safety_active = true;
            ESP_LOGW(TAG, "PROTECCIÓN: T = %.1f °C >= %.1f °C -> inyector y extractor forzados a ON",
                     temp, c->safety_temp);
            s_changed = true;
        } else if (s.safety_active && temp < c->safety_temp - SAFETY_HYSTERESIS) {
            s.safety_active = false;
            ESP_LOGW(TAG, "PROTECCIÓN desactivada: T = %.1f °C", temp);
            s_changed = true;
        }
    }
    /* Si el BME280 falla, se conserva la última decisión de histéresis
     * y la protección no se desactiva hasta tener lecturas de nuevo. */

    /* --- Renovación de aire periódica --- */
    if (c->renew_enabled) {
        if (!s.renew_active &&
            t - s.last_renew_us >= (int64_t)c->renew_interval_min * 60 * US_PER_S) {
            s.renew_active = true;
            s.renew_end_us = t + (int64_t)c->renew_duration_s * US_PER_S;
            ESP_LOGI(TAG, "Renovación de aire: inicio (%lu s)", (unsigned long)c->renew_duration_s);
        } else if (s.renew_active && t >= s.renew_end_us) {
            s.renew_active = false;
            s.last_renew_us = t;
            ESP_LOGI(TAG, "Renovación de aire: fin");
        }
    } else if (s.renew_active) {
        s.renew_active = false;
        s.last_renew_us = t;
    }

    /* --- Estado final de cada ventilador --- */
    bool ext = (s.act[ACT_EXTRACTOR].mode == MODE_AUTO)
               ? (s.ext_auto_on || s.renew_active)
               : s.act[ACT_EXTRACTOR].manual_on;
    bool inj = (s.act[ACT_INJECTOR].mode == MODE_AUTO)
               ? (s.inj_auto_on || s.renew_active)
               : s.act[ACT_INJECTOR].manual_on;

    if (s.safety_active) {
        ext = true;
        inj = true;
    }
    set_fan_locked(ACT_EXTRACTOR, ext, s.safety_active ? "protección" : "lógica");
    set_fan_locked(ACT_INJECTOR, inj, s.safety_active ? "protección" : "lógica");
}

/* ======================================================================= */
/* Horario de luz y LED RGB                                                */
/* ======================================================================= */

static void update_light_schedule_locked(int64_t t)
{
    time_t now;
    time(&now);
    struct tm tm;
    localtime_r(&now, &tm);

    const bool synced = (tm.tm_year + 1900) >= 2024;
    if (synced != s.time_synced) {
        s.time_synced = synced;
        if (synced) {
            ESP_LOGI(TAG, "Hora local disponible: %02d/%02d/%04d %02d:%02d:%02d",
                     tm.tm_mday, tm.tm_mon + 1, tm.tm_year + 1900, tm.tm_hour, tm.tm_min, tm.tm_sec);
        }
    }

    bool in_period = false;
    if (synced) {
        const int m   = tm.tm_hour * 60 + tm.tm_min;
        const int on  = s.cfg.light_on_min;
        const int off = s.cfg.light_off_min;
        in_period = (on < off) ? (m >= on && m < off)      /* horario normal       */
                               : (m >= on || m < off);     /* cruza la medianoche  */
    }

    if (in_period != s.grow_period) {
        s.grow_period = in_period;
        if (in_period) {
            s.grow_start_us = t;
            s.grow_purple_ms = 0;
            ESP_LOGI(TAG, "LUZ: INICIO del horario de cultivo a las %02d:%02d:%02d",
                     tm.tm_hour, tm.tm_min, tm.tm_sec);
        } else {
            const int64_t dur_min = (t - s.grow_start_us) / (60 * US_PER_S);
            ESP_LOGI(TAG, "LUZ: FIN del horario de cultivo a las %02d:%02d:%02d. "
                     "Duración %lldh%02lldm; LED en morado %lldh%02lldm",
                     tm.tm_hour, tm.tm_min, tm.tm_sec,
                     (long long)(dur_min / 60), (long long)(dur_min % 60),
                     (long long)(s.grow_purple_ms / 3600000), (long long)((s.grow_purple_ms / 60000) % 60));
        }
    }
}

/* Prioridad: azul > rojo parpadeando > blanco > amarillo > morado > verde */
static rgb_pattern_t choose_led_locked(void)
{
    if (s.act[ACT_PUMP].on) {
        return RGB_BLUE;
    }
    if (s.sensor_error || s.temp_alarm) {
        return RGB_RED_BLINK;
    }
    for (int i = 0; i < ACT_COUNT; i++) {
        if (s.act[i].mode == MODE_MANUAL) {
            return RGB_WHITE;
        }
    }
    if (!wifi_mqtt_is_wifi_connected()) {
        return RGB_YELLOW;
    }
    if (s.grow_period) {
        return RGB_PURPLE;
    }
    return RGB_GREEN_DIM;
}

static void update_led_locked(void)
{
    const rgb_pattern_t p = choose_led_locked();
    const rgb_pattern_t old = rgb_get_pattern();
    if (p != old) {
        ESP_LOGI(TAG, "LED: %s -> %s", rgb_pattern_name(old), rgb_pattern_name(p));
        rgb_set_pattern(p);
    }
}

/* ======================================================================= */
/* Ciclo principal (cada 2 s)                                              */
/* ======================================================================= */

static void read_sensors(void)
{
    /* Copia de la calibración (sin bloquear durante la lectura del ADC) */
    uint16_t dry[SOIL_SENSOR_COUNT], wet[SOIL_SENSOR_COUNT];
    lock();
    memcpy(dry, s.cfg.soil_dry, sizeof(dry));
    memcpy(wet, s.cfg.soil_wet, sizeof(wet));
    const uint32_t cycles = s.cycles;
    unlock();

    soil_light_data_t soil;
    sensors_read(dry, wet, &soil);

    bme280_data_t env = { 0 };
    esp_err_t berr = ESP_FAIL;
    if (!bme280_is_ready() && (cycles % BME_RETRY_CYCLES) == 0) {
        bme280_reinit();
    }
    if (bme280_is_ready()) {
        berr = bme280_read(&env);
    }

    lock();
    s.soil = soil;
    s.have_readings = true;
    const bool was_ok = s.bme_ok;
    s.bme_ok = (berr == ESP_OK);
    if (s.bme_ok) {
        s.temp_c = env.temperature_c;
        s.press_hpa = env.pressure_hpa;
        s.hum_valid = env.humidity_valid;
        s.hum_pct = env.humidity_pct;
    } else {
        s.hum_valid = false;
    }
    if (was_ok && !s.bme_ok) {
        ESP_LOGE(TAG, "BME280 sin lecturas válidas");
    }

    bool soil_err = false;
    for (int i = 0; i < SOIL_SENSOR_COUNT; i++) {
        if (soil.enabled[i] && (soil.disconnected[i] || soil.raw[i] < 0)) {
            soil_err = true;
        }
    }
    s.sensor_error = !s.bme_ok || soil_err || soil.light_pct < 0;
    s.temp_alarm = s.bme_ok && s.temp_c >= s.cfg.alarm_temp;
    unlock();
}

static void run_cycle(int64_t t)
{
    read_sensors();

    lock();
    s.cycles++;
    const s2g_config_t *c = &s.cfg;

    /* 1) Regreso automático de MANUAL a AUTO */
    const int64_t manual_to = (int64_t)c->manual_timeout_min * 60 * US_PER_S;
    for (int i = 0; i < ACT_COUNT; i++) {
        if (s.act[i].mode == MODE_MANUAL && t - s.act[i].manual_since_us >= manual_to) {
            if (i == ACT_PUMP && s.act[i].on) {
                s.pump_restore_auto = true;   /* termina el riego y luego pasa a AUTO */
                continue;
            }
            s.act[i].mode = MODE_AUTO;
            s_changed = true;
            ESP_LOGI(TAG, "%s: MANUAL -> AUTO (pasaron %lu min sin cambios)",
                     control_actuator_name((actuator_t)i), (unsigned long)c->manual_timeout_min);
        }
    }

    /* 2) Ventiladores */
    evaluate_fans_locked(t);

    /* 3) Riego automático */
    if (s.act[ACT_PUMP].mode == MODE_AUTO && !s.act[ACT_PUMP].on &&
        s.cycles > IRRIGATION_WARMUP_CYCLES && s.soil.avg_pct >= 0 &&
        s.soil.avg_pct < c->soil_threshold_pct) {
        const bool interval_ok = (s.last_irrigation_end_us == 0) ||
            (t - s.last_irrigation_end_us >= (int64_t)c->pump_min_interval_s * US_PER_S);
        if (interval_ok) {
            pump_start_locked(c->pump_max_ms, "automático");
        }
    }

    /* 4) Horario de luz y LED */
    update_light_schedule_locked(t);
    update_led_locked();
    if (s.grow_period && rgb_get_pattern() == RGB_PURPLE) {
        s.grow_purple_ms += CONTROL_CYCLE_MS;
    }
    unlock();
}

/* Revisa si la bomba debe apagarse (se llama en cada vuelta de la tarea) */
static void check_pump(int64_t t)
{
    lock();
    if (s.act[ACT_PUMP].on && t >= s.pump_end_us) {
        pump_stop_locked("tiempo cumplido");
    }
    unlock();
}

/* ======================================================================= */
/* Órdenes                                                                 */
/* ======================================================================= */

static void do_calibration(bool dry)
{
    int raw[SOIL_SENSOR_COUNT];
    sensors_read_soil_raw(raw, ADC_CAL_SAMPLES);

    lock();
    s2g_config_t cfg = s.cfg;
    unlock();

    int ok = 0;
    for (int i = 0; i < SOIL_SENSOR_COUNT; i++) {
        if (raw[i] < 0) {
            continue;
        }
        const uint16_t other = dry ? cfg.soil_wet[i] : cfg.soil_dry[i];
        const bool valid = dry ? (raw[i] >= other + SOIL_CAL_MIN_SPAN)
                               : (raw[i] + SOIL_CAL_MIN_SPAN <= other);
        if (!valid) {
            ESP_LOGW(TAG, "Calibración %s del sensor #%d rechazada: crudo %d vs %s %u",
                     dry ? "SECO" : "MOJADO", i + 1, raw[i], dry ? "mojado" : "seco", other);
            continue;
        }
        if (dry) {
            cfg.soil_dry[i] = (uint16_t)raw[i];
        } else {
            cfg.soil_wet[i] = (uint16_t)raw[i];
        }
        ok++;
        ESP_LOGI(TAG, "Calibración %s sensor #%d = %d", dry ? "SECO" : "MOJADO", i + 1, raw[i]);
    }

    if (ok > 0) {
        lock();
        memcpy(s.cfg.soil_dry, cfg.soil_dry, sizeof(cfg.soil_dry));
        memcpy(s.cfg.soil_wet, cfg.soil_wet, sizeof(cfg.soil_wet));
        cfg = s.cfg;
        unlock();
        storage_save_config(&cfg);
    }
    ESP_LOGI(TAG, "Calibración %s: %d de %d sensores actualizados", dry ? "SECO" : "MOJADO", ok, SOIL_SENSOR_COUNT);
}

static void set_manual_locked(actuator_t a, int64_t t)
{
    if (s.act[a].mode != MODE_MANUAL) {
        ESP_LOGI(TAG, "%s: AUTO -> MANUAL", control_actuator_name(a));
    }
    s.act[a].mode = MODE_MANUAL;
    s.act[a].manual_since_us = t;
    s_changed = true;
}

static void set_auto_locked(actuator_t a)
{
    if (s.act[a].mode != MODE_AUTO) {
        ESP_LOGI(TAG, "%s: MANUAL -> AUTO", control_actuator_name(a));
        s_changed = true;
    }
    s.act[a].mode = MODE_AUTO;
    if (a == ACT_PUMP) {
        s.pump_restore_auto = false;
    }
}

static void handle_command(const control_cmd_t *cmd)
{
    const int64_t t = now_us();
    ESP_LOGI(TAG, "Orden desde %s: %s / acción %d / %lu s", source_name(cmd->source),
             control_actuator_name(cmd->actuator), cmd->action, (unsigned long)cmd->seconds);

    if (cmd->action == CMD_CAL_DRY || cmd->action == CMD_CAL_WET) {
        do_calibration(cmd->action == CMD_CAL_DRY);
        return;
    }

    lock();
    switch (cmd->actuator) {
    case ACT_PUMP:
        if (cmd->action == CMD_WATER) {
            if (s.act[ACT_PUMP].on) {
                ESP_LOGW(TAG, "Riego manual ignorado: la bomba ya está regando");
                break;
            }
            const bool was_auto = (s.act[ACT_PUMP].mode == MODE_AUTO);
            set_manual_locked(ACT_PUMP, t);
            s.pump_restore_auto = was_auto;   /* vuelve al modo anterior */
            pump_start_locked(cmd->seconds * 1000u, "manual");
        } else if (cmd->action == CMD_OFF) {
            set_manual_locked(ACT_PUMP, t);
            s.pump_restore_auto = false;
            pump_stop_locked("detenido por el usuario");
        } else if (cmd->action == CMD_AUTO) {
            set_auto_locked(ACT_PUMP);
        }
        break;

    case ACT_INJECTOR:
    case ACT_EXTRACTOR:
        if (cmd->action == CMD_ON || cmd->action == CMD_OFF) {
            set_manual_locked(cmd->actuator, t);
            s.act[cmd->actuator].manual_on = (cmd->action == CMD_ON);
            if (s.safety_active && cmd->action == CMD_OFF) {
                ESP_LOGW(TAG, "%s sigue encendido: protección por temperatura activa",
                         control_actuator_name(cmd->actuator));
            }
        } else if (cmd->action == CMD_AUTO) {
            set_auto_locked(cmd->actuator);
        }
        break;

    case ACT_ALL:
        for (int i = 0; i < ACT_COUNT; i++) {
            set_auto_locked((actuator_t)i);
        }
        break;

    default:
        break;
    }

    /* Se reevalúa de inmediato para que el cambio sea instantáneo */
    evaluate_fans_locked(t);
    update_led_locked();
    unlock();
}

esp_err_t control_submit(const control_cmd_t *cmd, char *err, size_t err_len)
{
    if (cmd == NULL || s_queue == NULL) {
        set_err(err, err_len, "control no inicializado");
        return ESP_ERR_INVALID_STATE;
    }

    if (cmd->action != CMD_CAL_DRY && cmd->action != CMD_CAL_WET) {
        lock();
        const uint32_t max_s = s.cfg.pump_manual_max_s;
        const bool pump_on = s.act[ACT_PUMP].on;
        unlock();

        switch (cmd->actuator) {
        case ACT_PUMP:
            if (cmd->action == CMD_WATER) {
                if (cmd->seconds < 1 || cmd->seconds > max_s) {
                    char m[64];
                    snprintf(m, sizeof(m), "segundos debe estar entre 1 y %lu", (unsigned long)max_s);
                    set_err(err, err_len, m);
                    return ESP_ERR_INVALID_ARG;
                }
                if (pump_on) {
                    set_err(err, err_len, "la bomba ya esta regando");
                    return ESP_ERR_INVALID_STATE;
                }
            } else if (cmd->action == CMD_ON) {
                set_err(err, err_len, "la bomba solo acepta 'regar' con segundos (nunca ON indefinido)");
                return ESP_ERR_NOT_SUPPORTED;
            } else if (cmd->action != CMD_OFF && cmd->action != CMD_AUTO) {
                set_err(err, err_len, "accion no valida para la bomba");
                return ESP_ERR_INVALID_ARG;
            }
            break;
        case ACT_INJECTOR:
        case ACT_EXTRACTOR:
            if (cmd->action != CMD_ON && cmd->action != CMD_OFF && cmd->action != CMD_AUTO) {
                set_err(err, err_len, "acciones validas para ventiladores: on, off, auto");
                return ESP_ERR_INVALID_ARG;
            }
            break;
        case ACT_ALL:
            if (cmd->action != CMD_AUTO) {
                set_err(err, err_len, "'todos' solo acepta la accion auto");
                return ESP_ERR_INVALID_ARG;
            }
            break;
        default:
            set_err(err, err_len, "actuador desconocido");
            return ESP_ERR_INVALID_ARG;
        }
    }

    if (xQueueSend(s_queue, cmd, pdMS_TO_TICKS(100)) != pdTRUE) {
        set_err(err, err_len, "cola de ordenes llena");
        return ESP_ERR_TIMEOUT;
    }
    return ESP_OK;
}

/* ======================================================================= */
/* Tarea                                                                   */
/* ======================================================================= */

static void apply_outputs(void)
{
    lock();
    const bool pump = s.act[ACT_PUMP].on;
    const bool inj  = s.act[ACT_INJECTOR].on;
    const bool ext  = s.act[ACT_EXTRACTOR].on;
    unlock();
    relays_set(RELAY_PUMP, pump);
    relays_set(RELAY_INJECTOR, inj);
    relays_set(RELAY_EXTRACTOR, ext);
}

static void control_task(void *arg)
{
    (void)arg;
    int64_t next_cycle = now_us();

    for (;;) {
        int64_t t = now_us();

        /* Espera hasta el próximo ciclo o hasta el fin del riego, lo que ocurra antes */
        int64_t deadline = next_cycle;
        lock();
        if (s.act[ACT_PUMP].on && s.pump_end_us < deadline) {
            deadline = s.pump_end_us;
        }
        unlock();
        int64_t wait_us = deadline - t;
        TickType_t wait = (wait_us > 0) ? pdMS_TO_TICKS((wait_us + 999) / 1000) : 0;

        control_cmd_t cmd;
        if (xQueueReceive(s_queue, &cmd, wait) == pdTRUE) {
            handle_command(&cmd);
        }

        t = now_us();
        check_pump(t);

        if (t >= next_cycle) {
            run_cycle(t);
            next_cycle += (int64_t)CONTROL_CYCLE_MS * US_PER_MS;
            if (next_cycle <= t) {
                next_cycle = t + (int64_t)CONTROL_CYCLE_MS * US_PER_MS;
            }
        }

        /* Los relés siempre reflejan el estado lógico */
        apply_outputs();

        if (s_changed) {
            s_changed = false;
            lock();
            update_led_locked();
            unlock();
            fire_change_callbacks();
        }
    }
}

esp_err_t control_init(void)
{
    s_mutex = xSemaphoreCreateMutex();
    s_queue = xQueueCreate(CONTROL_QUEUE_LEN, sizeof(control_cmd_t));
    if (s_mutex == NULL || s_queue == NULL) {
        return ESP_ERR_NO_MEM;
    }

    memset(&s, 0, sizeof(s));
    storage_load_config(&s.cfg);
    for (int i = 0; i < ACT_COUNT; i++) {
        s.act[i].mode = MODE_AUTO;
        s.act[i].on = false;
    }
    s.last_renew_us = now_us();
    s.soil.avg_pct = -1;
    s.soil.light_pct = -1;

    const esp_timer_create_args_t targs = {
        .callback = pump_watchdog_cb,
        .name     = "pump_wd",
    };
    esp_err_t err = esp_timer_create(&targs, &s_pump_watchdog);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "No se pudo crear el watchdog de la bomba: %s", esp_err_to_name(err));
        return err;
    }
    ESP_LOGI(TAG, "Control listo. Umbral suelo %u %%, riego %lu ms, espera %lu s",
             s.cfg.soil_threshold_pct, (unsigned long)s.cfg.pump_max_ms,
             (unsigned long)s.cfg.pump_min_interval_s);
    return ESP_OK;
}

esp_err_t control_start(void)
{
    BaseType_t ok = xTaskCreatePinnedToCore(control_task, "control", 4096, NULL, 6, NULL, 1);
    return (ok == pdPASS) ? ESP_OK : ESP_ERR_NO_MEM;
}

/* ======================================================================= */
/* Lectura del estado                                                      */
/* ======================================================================= */

void control_get_snapshot(control_snapshot_t *o)
{
    const int64_t t = now_us();
    lock();
    o->bme_ok    = s.bme_ok;
    o->hum_valid = s.hum_valid;
    o->temp_c    = s.temp_c;
    o->hum_pct   = s.hum_pct;
    o->press_hpa = s.press_hpa;
    o->soil      = s.soil;
    for (int i = 0; i < ACT_COUNT; i++) {
        o->on[i]   = s.act[i].on;
        o->mode[i] = s.act[i].mode;
    }
    o->watering         = s.act[ACT_PUMP].on;
    o->watering_left_ms = (s.act[ACT_PUMP].on && s.pump_end_us > t)
                          ? (uint32_t)((s.pump_end_us - t) / US_PER_MS) : 0;
    o->safety_active    = s.safety_active;
    o->renew_active     = s.renew_active;
    o->grow_period      = s.grow_period;
    o->time_synced      = s.time_synced;
    o->sensor_error     = s.sensor_error;
    o->temp_alarm       = s.temp_alarm;
    o->irrigation_count = s.irrigation_count;
    o->minutes_since_irrigation = (s.last_irrigation_end_us == 0)
        ? -1 : (int32_t)((t - s.last_irrigation_end_us) / (60 * US_PER_S));
    unlock();
}

void control_get_config(s2g_config_t *out)
{
    lock();
    *out = s.cfg;
    unlock();
}

/* ======================================================================= */
/* JSON                                                                    */
/* ======================================================================= */

static int append(char *buf, size_t len, int pos, const char *fmt, ...) __attribute__((format(printf, 4, 5)));
static int append(char *buf, size_t len, int pos, const char *fmt, ...)
{
    if (pos < 0 || (size_t)pos >= len) {
        return -1;
    }
    va_list ap;
    va_start(ap, fmt);
    int n = vsnprintf(buf + pos, len - pos, fmt, ap);
    va_end(ap);
    if (n < 0 || (size_t)(pos + n) >= len) {
        return -1;
    }
    return pos + n;
}

int control_data_to_json(char *buf, size_t len)
{
    control_snapshot_t d;
    control_get_snapshot(&d);
    int p = 0;
    p = append(buf, len, p, "{");
    if (d.bme_ok) {
        p = append(buf, len, p, "\"temp\":%.1f,\"pres\":%.1f,", d.temp_c, d.press_hpa);
    } else {
        p = append(buf, len, p, "\"temp\":null,\"pres\":null,");
    }
    if (d.hum_valid) {
        p = append(buf, len, p, "\"hum\":%.1f,", d.hum_pct);
    } else {
        p = append(buf, len, p, "\"hum\":null,");
    }
    if (d.soil.light_pct >= 0) {
        p = append(buf, len, p, "\"luz\":%d,", d.soil.light_pct);
    } else {
        p = append(buf, len, p, "\"luz\":null,");
    }
    p = append(buf, len, p, "\"suelo\":[");
    for (int i = 0; i < SOIL_SENSOR_COUNT; i++) {
        if (d.soil.pct[i] >= 0) {
            p = append(buf, len, p, "%s%d", i ? "," : "", d.soil.pct[i]);
        } else {
            p = append(buf, len, p, "%snull", i ? "," : "");
        }
    }
    p = append(buf, len, p, "],");
    if (d.soil.avg_pct >= 0) {
        p = append(buf, len, p, "\"suelo_prom\":%d,", d.soil.avg_pct);
    } else {
        p = append(buf, len, p, "\"suelo_prom\":null,");
    }
    for (int i = 0; i < ACT_COUNT; i++) {
        p = append(buf, len, p, "\"%s\":{\"on\":%s,\"modo\":\"%s\"},",
                   control_actuator_name((actuator_t)i), d.on[i] ? "true" : "false",
                   control_mode_name(d.mode[i]));
    }
    if (d.minutes_since_irrigation >= 0) {
        p = append(buf, len, p, "\"min_riego\":%ld,", (long)d.minutes_since_irrigation);
    } else {
        p = append(buf, len, p, "\"min_riego\":null,");
    }
    p = append(buf, len, p,
               "\"riegos\":%lu,\"regando_ms\":%lu,\"proteccion\":%s,\"renovacion\":%s,"
               "\"cultivo\":%s,\"error_sensor\":%s}",
               (unsigned long)d.irrigation_count, (unsigned long)d.watering_left_ms,
               d.safety_active ? "true" : "false", d.renew_active ? "true" : "false",
               d.grow_period ? "true" : "false", d.sensor_error ? "true" : "false");
    return p;
}

int control_config_to_json(char *buf, size_t len)
{
    s2g_config_t c;
    control_get_config(&c);
    int p = 0;
    p = append(buf, len, p,
               "{\"umbral_suelo\":%u,\"riego_ms\":%lu,\"riego_manual_max_s\":%lu,\"espera_riego_s\":%lu,"
               "\"ext_on_t\":%.1f,\"ext_off_t\":%.1f,\"ext_on_h\":%.1f,\"ext_off_h\":%.1f,"
               "\"iny_on_t\":%.1f,\"iny_off_t\":%.1f,\"seguridad_t\":%.1f,\"alarma_t\":%.1f,"
               "\"renov_on\":%s,\"renov_int_min\":%lu,\"renov_dur_s\":%lu,"
               "\"luz_inicio\":\"%02u:%02u\",\"luz_fin\":\"%02u:%02u\",\"manual_min\":%lu,",
               c.soil_threshold_pct, (unsigned long)c.pump_max_ms, (unsigned long)c.pump_manual_max_s,
               (unsigned long)c.pump_min_interval_s,
               c.ext_on_temp, c.ext_off_temp, c.ext_on_hum, c.ext_off_hum,
               c.inj_on_temp, c.inj_off_temp, c.safety_temp, c.alarm_temp,
               c.renew_enabled ? "true" : "false", (unsigned long)c.renew_interval_min,
               (unsigned long)c.renew_duration_s,
               c.light_on_min / 60, c.light_on_min % 60, c.light_off_min / 60, c.light_off_min % 60,
               (unsigned long)c.manual_timeout_min);
    p = append(buf, len, p, "\"cal_seco\":[");
    for (int i = 0; i < SOIL_SENSOR_COUNT; i++) {
        p = append(buf, len, p, "%s%u", i ? "," : "", c.soil_dry[i]);
    }
    p = append(buf, len, p, "],\"cal_mojado\":[");
    for (int i = 0; i < SOIL_SENSOR_COUNT; i++) {
        p = append(buf, len, p, "%s%u", i ? "," : "", c.soil_wet[i]);
    }
    p = append(buf, len, p, "]}");
    return p;
}

/* Lee un número opcional y valida su rango.
 * Devuelve 1 si estaba y es válido, 0 si no estaba, -1 si es inválido. */
static int json_num(const cJSON *root, const char *key, double min, double max, double *out,
                    char *err, size_t err_len)
{
    const cJSON *it = cJSON_GetObjectItemCaseSensitive(root, key);
    if (it == NULL) {
        return 0;
    }
    if (!cJSON_IsNumber(it) || it->valuedouble < min || it->valuedouble > max) {
        snprintf(err, err_len, "'%s' debe ser un numero entre %g y %g", key, min, max);
        return -1;
    }
    *out = it->valuedouble;
    return 1;
}

static int json_hhmm(const cJSON *root, const char *key, uint16_t *out, char *err, size_t err_len)
{
    const cJSON *it = cJSON_GetObjectItemCaseSensitive(root, key);
    if (it == NULL) {
        return 0;
    }
    unsigned h, m;
    char extra;
    if (!cJSON_IsString(it) || sscanf(it->valuestring, "%u:%u%c", &h, &m, &extra) != 2 || h > 23 || m > 59) {
        snprintf(err, err_len, "'%s' debe tener formato \"HH:MM\"", key);
        return -1;
    }
    *out = (uint16_t)(h * 60 + m);
    return 1;
}

static int json_cal_array(const cJSON *root, const char *key, uint16_t out[SOIL_SENSOR_COUNT],
                          char *err, size_t err_len)
{
    const cJSON *arr = cJSON_GetObjectItemCaseSensitive(root, key);
    if (arr == NULL) {
        return 0;
    }
    if (!cJSON_IsArray(arr) || cJSON_GetArraySize(arr) != SOIL_SENSOR_COUNT) {
        snprintf(err, err_len, "'%s' debe ser un arreglo de %d numeros", key, SOIL_SENSOR_COUNT);
        return -1;
    }
    for (int i = 0; i < SOIL_SENSOR_COUNT; i++) {
        const cJSON *v = cJSON_GetArrayItem(arr, i);
        if (!cJSON_IsNumber(v) || v->valuedouble < 0 || v->valuedouble > ADC_MAX_RAW) {
            snprintf(err, err_len, "'%s'[%d] debe estar entre 0 y %d", key, i, ADC_MAX_RAW);
            return -1;
        }
        out[i] = (uint16_t)v->valueint;
    }
    return 1;
}

esp_err_t control_config_from_json(const char *json, char *err, size_t err_len)
{
    cJSON *root = cJSON_Parse(json);
    if (root == NULL || !cJSON_IsObject(root)) {
        cJSON_Delete(root);
        set_err(err, err_len, "JSON de configuracion invalido");
        return ESP_ERR_INVALID_ARG;
    }

    s2g_config_t c;
    control_get_config(&c);
    double v;
    int r;
    bool bad = false;

#define NUM_FIELD(key, min, max, dst, type)                                   \
    do {                                                                      \
        if (!bad) {                                                           \
            r = json_num(root, key, min, max, &v, err, err_len);              \
            if (r < 0) bad = true;                                            \
            else if (r > 0) dst = (type)v;                                    \
        }                                                                     \
    } while (0)

    NUM_FIELD("umbral_suelo",       0, 100,  c.soil_threshold_pct, uint8_t);
    NUM_FIELD("riego_ms",           100, PUMP_HARD_LIMIT_MS, c.pump_max_ms, uint32_t);
    NUM_FIELD("riego_manual_max_s", 1, PUMP_HARD_LIMIT_MS / 1000, c.pump_manual_max_s, uint32_t);
    NUM_FIELD("espera_riego_s",     0, 86400, c.pump_min_interval_s, uint32_t);
    NUM_FIELD("ext_on_t",           0, 60,   c.ext_on_temp, float);
    NUM_FIELD("ext_off_t",          0, 60,   c.ext_off_temp, float);
    NUM_FIELD("ext_on_h",           0, 100,  c.ext_on_hum, float);
    NUM_FIELD("ext_off_h",          0, 100,  c.ext_off_hum, float);
    NUM_FIELD("iny_on_t",           0, 60,   c.inj_on_temp, float);
    NUM_FIELD("iny_off_t",          0, 60,   c.inj_off_temp, float);
    NUM_FIELD("seguridad_t",        25, 60,  c.safety_temp, float);
    NUM_FIELD("alarma_t",           15, 60,  c.alarm_temp, float);
    NUM_FIELD("renov_int_min",      1, 1440, c.renew_interval_min, uint32_t);
    NUM_FIELD("renov_dur_s",        5, 3600, c.renew_duration_s, uint32_t);
    NUM_FIELD("manual_min",         1, 1440, c.manual_timeout_min, uint32_t);
#undef NUM_FIELD

    if (!bad) {
        const cJSON *ren = cJSON_GetObjectItemCaseSensitive(root, "renov_on");
        if (ren != NULL) {
            if (!cJSON_IsBool(ren)) {
                set_err(err, err_len, "'renov_on' debe ser true o false");
                bad = true;
            } else {
                c.renew_enabled = cJSON_IsTrue(ren) ? 1 : 0;
            }
        }
    }
    if (!bad && json_hhmm(root, "luz_inicio", &c.light_on_min, err, err_len) < 0) bad = true;
    if (!bad && json_hhmm(root, "luz_fin", &c.light_off_min, err, err_len) < 0) bad = true;
    if (!bad && json_cal_array(root, "cal_seco", c.soil_dry, err, err_len) < 0) bad = true;
    if (!bad && json_cal_array(root, "cal_mojado", c.soil_wet, err, err_len) < 0) bad = true;
    cJSON_Delete(root);

    /* Validaciones de coherencia */
    if (!bad) {
        if (c.ext_off_temp >= c.ext_on_temp) {
            set_err(err, err_len, "ext_off_t debe ser menor que ext_on_t"); bad = true;
        } else if (c.ext_off_hum >= c.ext_on_hum) {
            set_err(err, err_len, "ext_off_h debe ser menor que ext_on_h"); bad = true;
        } else if (c.inj_off_temp >= c.inj_on_temp) {
            set_err(err, err_len, "iny_off_t debe ser menor que iny_on_t"); bad = true;
        } else if (c.renew_duration_s >= c.renew_interval_min * 60) {
            set_err(err, err_len, "renov_dur_s debe ser menor que el intervalo"); bad = true;
        } else if (c.light_on_min == c.light_off_min) {
            set_err(err, err_len, "luz_inicio y luz_fin no pueden ser iguales"); bad = true;
        }
        for (int i = 0; !bad && i < SOIL_SENSOR_COUNT; i++) {
            if (c.soil_dry[i] < c.soil_wet[i] + SOIL_CAL_MIN_SPAN) {
                char m[80];
                snprintf(m, sizeof(m), "sensor %d: cal_seco debe ser al menos %d mayor que cal_mojado",
                         i + 1, SOIL_CAL_MIN_SPAN);
                set_err(err, err_len, m);
                bad = true;
            }
        }
    }
    if (bad) {
        ESP_LOGW(TAG, "Configuración rechazada: %s", err ? err : "");
        return ESP_ERR_INVALID_ARG;
    }

    lock();
    s.cfg = c;
    unlock();
    ESP_LOGI(TAG, "Configuración actualizada por BLE");
    return storage_save_config(&c);
}
