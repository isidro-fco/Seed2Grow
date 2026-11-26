/*
 * main.c - Seed2Grow: mini invernadero inteligente IoT (ESP32 + ESP-IDF).
 *
 * Orden de arranque:
 *   1. Relés apagados (antes que cualquier otra cosa).
 *   2. NVS, LED RGB, bus I2C, OLED, BME280 y ADC.
 *   3. Tarea de control (funciona sin Internet).
 *   4. Wi-Fi + MQTT y BLE (opcionales: si fallan, el control sigue).
 *   5. Tarea de pantalla.
 *
 * Tareas:
 *   control    (prio 6, core 1)  sensores + lógica + cola de órdenes
 *   display    (prio 2, core 1)  OLED cada 2 s o al cambiar un actuador
 *   net        (prio 4, core 0)  Wi-Fi, SNTP, MQTT
 *   ble_notify (prio 3, core 0)  notificaciones BLE
 *   nimble_host                  pila BLE
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "driver/i2c_master.h"
#include "esp_log.h"
#include "esp_system.h"
#include "esp_timer.h"

#include "config.h"
#include "relays.h"
#include "storage.h"
#include "rgb.h"
#include "bme280.h"
#include "ssd1306.h"
#include "sensors.h"
#include "control.h"
#include "wifi_mqtt.h"
#include "ble.h"

static const char *TAG = "main";

static i2c_master_bus_handle_t s_i2c_bus;
static TaskHandle_t s_display_task;

/* ======================================================================= */
/* Pantalla OLED                                                           */
/* ======================================================================= */

static void display_notify(void)
{
    if (s_display_task) {
        xTaskNotifyGive(s_display_task);
    }
}

static const char *on_off(bool on)
{
    return on ? "ON" : "OFF";
}

static char mode_char(act_mode_t m)
{
    return (m == MODE_MANUAL) ? 'M' : 'A';
}

/* Letrero de sensores de suelo (solo lo usa la tarea de pantalla) */
static char s_soil_text[64];   /* texto completo, más largo que la pantalla */
static int  s_soil_text_px;    /* ancho del texto en píxeles                */
static int  s_soil_offset;     /* desplazamiento actual en píxeles          */

/* Dibuja el renglón del letrero en el framebuffer (no lo envía) */
static void draw_soil_marquee(void)
{
    ssd1306_clear_line(OLED_SOIL_LINE);
    if (s_soil_text_px <= 0) {
        return;
    }
    s_soil_offset %= s_soil_text_px;
    /* Se dibuja el texto varias veces seguidas para que dé la vuelta sin huecos */
    for (int x = -s_soil_offset; x < SSD1306_WIDTH; x += s_soil_text_px) {
        ssd1306_draw_string(x, OLED_SOIL_LINE, s_soil_text);
    }
}

static void draw_screen(void)
{
    control_snapshot_t d;
    net_status_t net;
    control_get_snapshot(&d);
    wifi_mqtt_get_status(&net);
    char line[48];   /* la OLED muestra 21 caracteres; el resto se recorta */

    ssd1306_clear();

    /* 0: conectividad */
    snprintf(line, sizeof(line), "WiFi:%s MQTT:%s BLE:%c",
             net.wifi_connected ? "OK" : "--", net.mqtt_connected ? "OK" : "--",
             ble_is_connected() ? 'C' : '-');
    ssd1306_draw_string(0, 0, line);

    /* 1: ambiente */
    if (d.bme_ok) {
        char hum[12];
        if (d.hum_valid) snprintf(hum, sizeof(hum), "%2d%%", (int)(d.hum_pct + 0.5f));
        else             snprintf(hum, sizeof(hum), "--%%");
        snprintf(line, sizeof(line), "T:%4.1fC H:%s P:%4d", d.temp_c, hum, (int)(d.press_hpa + 0.5f));
    } else {
        snprintf(line, sizeof(line), "BME280: SIN LECTURA");
    }
    ssd1306_draw_string(0, 1, line);

    /* 2: luz y promedio de suelo */
    char luz[12], prom[12];
    if (d.soil.light_pct >= 0) snprintf(luz, sizeof(luz), "%3d%%", d.soil.light_pct);
    else                       snprintf(luz, sizeof(luz), " --");
    if (d.soil.avg_pct >= 0)   snprintf(prom, sizeof(prom), "%3d%%", d.soil.avg_pct);
    else                       snprintf(prom, sizeof(prom), " --");
    snprintf(line, sizeof(line), "Luz:%s Suelo:%s", luz, prom);
    ssd1306_draw_string(0, 2, line);

    /* 3: los 5 sensores de suelo en un letrero que se desplaza ("--" = desconectado).
     * Cada sensor ocupa siempre 10 caracteres, así el texto no "brinca" al cambiar. */
    int p = 0;
    for (int i = 0; i < SOIL_SENSOR_COUNT && p < (int)sizeof(s_soil_text); i++) {
        if (d.soil.pct[i] >= 0) {
            p += snprintf(s_soil_text + p, sizeof(s_soil_text) - p, "S%d:%3d%%   ", i + 1, d.soil.pct[i]);
        } else {
            p += snprintf(s_soil_text + p, sizeof(s_soil_text) - p, "S%d: --    ", i + 1);
        }
    }
    s_soil_text_px = (int)strlen(s_soil_text) * 6;
    draw_soil_marquee();

    /* 4: ventiladores */
    snprintf(line, sizeof(line), "INY:%-3s %c EXT:%-3s %c",
             on_off(d.on[ACT_INJECTOR]), mode_char(d.mode[ACT_INJECTOR]),
             on_off(d.on[ACT_EXTRACTOR]), mode_char(d.mode[ACT_EXTRACTOR]));
    ssd1306_draw_string(0, 4, line);

    /* 5: bomba */
    if (d.watering) {
        snprintf(line, sizeof(line), "BOMBA:ON  %c %lu.%lus", mode_char(d.mode[ACT_PUMP]),
                 (unsigned long)(d.watering_left_ms / 1000), (unsigned long)((d.watering_left_ms % 1000) / 100));
    } else {
        snprintf(line, sizeof(line), "BOMBA:OFF %c riegos:%lu", mode_char(d.mode[ACT_PUMP]),
                 (unsigned long)d.irrigation_count);
    }
    ssd1306_draw_string(0, 5, line);

    /* 6: último riego */
    if (d.minutes_since_irrigation >= 0) {
        snprintf(line, sizeof(line), "Ult. riego: %ld min", (long)d.minutes_since_irrigation);
    } else {
        snprintf(line, sizeof(line), "Ult. riego: --");
    }
    ssd1306_draw_string(0, 6, line);

    /* 7: alertas o reloj */
    bool invert = false;
    if (d.safety_active) {
        snprintf(line, sizeof(line), "!PROTECCION TEMP!");
        invert = true;
    } else if (d.sensor_error) {
        snprintf(line, sizeof(line), "!ERROR DE SENSOR!");
        invert = true;
    } else {
        char hhmm[8] = "--:--";
        if (d.time_synced) {
            time_t now = time(NULL);
            struct tm tm;
            localtime_r(&now, &tm);
            snprintf(hhmm, sizeof(hhmm), "%02d:%02d", tm.tm_hour, tm.tm_min);
        }
        snprintf(line, sizeof(line), "%s %s", hhmm,
                 d.renew_active ? "RENOVANDO AIRE" : d.grow_period ? "MODO CULTIVO" : "");
    }
    ssd1306_draw_string(0, 7, line);
    if (invert) {
        ssd1306_invert_line(7);
    }

    ssd1306_flush();
}

static void display_task(void *arg)
{
    (void)arg;
    int64_t last_full = 0;
    int64_t last_retry = 0;
    for (;;) {
        /* Despierta en cada paso del letrero, o antes si cambió un actuador */
        const bool changed = ulTaskNotifyTake(pdTRUE, pdMS_TO_TICKS(OLED_SCROLL_STEP_MS)) > 0;
        const int64_t now = esp_timer_get_time();

        if (!ssd1306_is_ready()) {
            if (now - last_retry >= 10 * 1000000LL) {   /* reintenta la OLED cada 10 s */
                last_retry = now;
                ssd1306_reinit();
                last_full = 0;                         /* redibuja todo al volver */
            }
            continue;
        }

        s_soil_offset += OLED_SCROLL_PX;
        if (changed || now - last_full >= (int64_t)DISPLAY_PERIOD_MS * 1000) {
            last_full = now;
            draw_screen();                             /* pantalla completa (incluye el letrero) */
        } else {
            draw_soil_marquee();                       /* solo avanza el letrero */
            ssd1306_flush_line(OLED_SOIL_LINE);
        }
    }
}

static void splash(void)
{
    if (!ssd1306_is_ready()) {
        return;
    }
    ssd1306_clear();
    ssd1306_draw_string(30, 2, "Seed2Grow");
    ssd1306_draw_string(18, 4, "Invernadero IoT");
    ssd1306_draw_string(42, 6, "v" FW_VERSION);
    ssd1306_flush();
}

/* ======================================================================= */
/* app_main                                                                */
/* ======================================================================= */

void app_main(void)
{
    /* 1) Lo primero: relés apagados */
    ESP_ERROR_CHECK(relays_init());

    ESP_LOGI(TAG, "==== Seed2Grow v%s ====", FW_VERSION);

    /* Zona horaria de Tijuana */
    setenv("TZ", TIMEZONE, 1);
    tzset();

    /* 2) Inicialización crítica */
    ESP_ERROR_CHECK(storage_init());

    if (rgb_init() != ESP_OK) {
        ESP_LOGE(TAG, "LED RGB no disponible (se continúa sin él)");
    }

    const i2c_master_bus_config_t bus_cfg = {
        .i2c_port = I2C_NUM_0,
        .sda_io_num = PIN_I2C_SDA,
        .scl_io_num = PIN_I2C_SCL,
        .clk_source = I2C_CLK_SRC_DEFAULT,
        .glitch_ignore_cnt = 7,
        .flags.enable_internal_pullup = true,
    };
    ESP_ERROR_CHECK(i2c_new_master_bus(&bus_cfg, &s_i2c_bus));

    if (ssd1306_init(s_i2c_bus, SSD1306_I2C_ADDR) == ESP_OK) {
        splash();
    } else {
        ESP_LOGE(TAG, "OLED no disponible (se reintentará)");
    }
    if (bme280_init(s_i2c_bus, BME280_I2C_ADDR) != ESP_OK) {
        ESP_LOGE(TAG, "BME280 no disponible (se reintentará)");
    }
    ESP_ERROR_CHECK(sensors_init());

    /* 3) Control: no depende de Internet */
    ESP_ERROR_CHECK(control_init());
    ESP_ERROR_CHECK(control_register_change_cb(display_notify));
    ESP_ERROR_CHECK(control_start());

    /* 4) Conectividad (si falla, el sistema sigue en modo local) */
    esp_err_t err = wifi_mqtt_init();
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "Wi-Fi/MQTT no disponible: %s. Modo local", esp_err_to_name(err));
    }
    err = ble_init();
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "BLE no disponible: %s", esp_err_to_name(err));
    }

    /* 5) Pantalla */
    vTaskDelay(pdMS_TO_TICKS(1500));   /* deja ver el splash */
    if (xTaskCreatePinnedToCore(display_task, "display", 4096, NULL, 2, &s_display_task, 1) != pdPASS) {
        ESP_LOGE(TAG, "No se pudo crear la tarea de pantalla");
    }

    ESP_LOGI(TAG, "Sistema en marcha. Memoria libre: %lu bytes", (unsigned long)esp_get_free_heap_size());
}
