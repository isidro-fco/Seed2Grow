/*
 * rgb.c - LED RGB por PWM (LEDC).
 *
 * Un esp_timer periódico aplica el patrón actual y se encarga del parpadeo.
 */
#include "rgb.h"

#include "driver/ledc.h"
#include "esp_timer.h"
#include "esp_log.h"
#include "config.h"

static const char *TAG = "rgb";

#define RGB_TIMER       LEDC_TIMER_0
#define RGB_MODE        LEDC_LOW_SPEED_MODE
#define RGB_RESOLUTION  LEDC_TIMER_8_BIT

static const ledc_channel_t s_channels[3] = { LEDC_CHANNEL_0, LEDC_CHANNEL_1, LEDC_CHANNEL_2 };
static const gpio_num_t     s_pins[3]     = { PIN_RGB_R, PIN_RGB_G, PIN_RGB_B };

static volatile rgb_pattern_t s_pattern = RGB_OFF;
static esp_timer_handle_t s_timer;
static bool s_blink_phase;
static uint8_t s_cur[3] = { 1, 1, 1 };   /* fuerza la primera escritura */

static void write_color(uint8_t r, uint8_t g, uint8_t b)
{
    const uint8_t v[3] = { r, g, b };
    for (int i = 0; i < 3; i++) {
        if (v[i] == s_cur[i]) {
            continue;
        }
        uint32_t duty = RGB_COMMON_ANODE ? (255u - v[i]) : v[i];
        if (ledc_set_duty(RGB_MODE, s_channels[i], duty) == ESP_OK) {
            ledc_update_duty(RGB_MODE, s_channels[i]);
            s_cur[i] = v[i];
        }
    }
}

static void apply_pattern(rgb_pattern_t p, bool phase)
{
    switch (p) {
    case RGB_BLUE:      write_color(0, 0, 255);   break;
    case RGB_RED_BLINK: write_color(phase ? 255 : 0, 0, 0); break;
    case RGB_WHITE:     write_color(200, 200, 200); break;
    case RGB_YELLOW:    write_color(255, 140, 0); break;
    case RGB_PURPLE:    write_color(255, 0, 255); break;   /* modo cultivo */
    case RGB_GREEN_DIM: write_color(0, 25, 0);    break;
    case RGB_OFF:
    default:            write_color(0, 0, 0);     break;
    }
}

/* El timer corre cada RGB_TICK_MS: es el ÚNICO que escribe en el LEDC,
 * así no hay carreras entre tareas. El parpadeo cambia de fase cada
 * RGB_BLINK_PERIOD_MS. */
#define RGB_TICK_MS 100
static void timer_cb(void *arg)
{
    (void)arg;
    static uint32_t ticks;
    if (++ticks >= (RGB_BLINK_PERIOD_MS / RGB_TICK_MS)) {
        ticks = 0;
        s_blink_phase = !s_blink_phase;
    }
    apply_pattern(s_pattern, s_blink_phase);
}

esp_err_t rgb_init(void)
{
    const ledc_timer_config_t tcfg = {
        .speed_mode      = RGB_MODE,
        .duty_resolution = RGB_RESOLUTION,
        .timer_num       = RGB_TIMER,
        .freq_hz         = RGB_PWM_FREQ_HZ,
        .clk_cfg         = LEDC_AUTO_CLK,
    };
    esp_err_t err = ledc_timer_config(&tcfg);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "ledc_timer_config: %s", esp_err_to_name(err));
        return err;
    }
    for (int i = 0; i < 3; i++) {
        const ledc_channel_config_t ccfg = {
            .gpio_num   = s_pins[i],
            .speed_mode = RGB_MODE,
            .channel    = s_channels[i],
            .intr_type  = LEDC_INTR_DISABLE,
            .timer_sel  = RGB_TIMER,
            .duty       = RGB_COMMON_ANODE ? 255 : 0,   /* empieza apagado */
            .hpoint     = 0,
        };
        err = ledc_channel_config(&ccfg);
        if (err != ESP_OK) {
            ESP_LOGE(TAG, "ledc_channel_config(%d): %s", i, esp_err_to_name(err));
            return err;
        }
    }
    write_color(0, 0, 0);

    const esp_timer_create_args_t targs = {
        .callback = timer_cb,
        .name     = "rgb",
    };
    err = esp_timer_create(&targs, &s_timer);
    if (err == ESP_OK) {
        err = esp_timer_start_periodic(s_timer, (uint64_t)RGB_TICK_MS * 1000ULL);
    }
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "esp_timer: %s", esp_err_to_name(err));
        return err;
    }
    ESP_LOGI(TAG, "LED RGB listo (%s)", RGB_COMMON_ANODE ? "ánodo común" : "cátodo común");
    return ESP_OK;
}

void rgb_set_pattern(rgb_pattern_t p)
{
    if (p == s_pattern) {
        return;
    }
    /* Se aplica en el siguiente tick del timer (<= 100 ms) */
    s_pattern = p;
}

rgb_pattern_t rgb_get_pattern(void)
{
    return s_pattern;
}

const char *rgb_pattern_name(rgb_pattern_t p)
{
    switch (p) {
    case RGB_BLUE:      return "azul (regando)";
    case RGB_RED_BLINK: return "rojo parpadeando (alerta)";
    case RGB_WHITE:     return "blanco (manual)";
    case RGB_YELLOW:    return "amarillo (sin Wi-Fi)";
    case RGB_PURPLE:    return "morado (modo cultivo)";
    case RGB_GREEN_DIM: return "verde tenue (normal)";
    default:            return "apagado";
    }
}
