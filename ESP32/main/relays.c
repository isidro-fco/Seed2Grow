/*
 * relays.c - Control de los relés.
 */
#include "relays.h"

#include "driver/gpio.h"
#include "esp_log.h"
#include "config.h"

static const char *TAG = "relays";

static const gpio_num_t s_pins[RELAY_COUNT] = {
    [RELAY_PUMP]      = PIN_RELAY_PUMP,
    [RELAY_INJECTOR]  = PIN_RELAY_INJECTOR,
    [RELAY_EXTRACTOR] = PIN_RELAY_EXTRACTOR,
};

static volatile bool s_state[RELAY_COUNT];

/* Nivel eléctrico según el estado lógico deseado */
static inline int level_for(bool on)
{
    return on ? RELAY_ACTIVE_LEVEL : !RELAY_ACTIVE_LEVEL;
}

esp_err_t relays_init(void)
{
    uint64_t mask = 0;

    /* 1) Primero se escribe el nivel "apagado" en el registro de salida,
     *    así cuando el pin pase a salida ya estará en 1 (relé apagado). */
    for (int i = 0; i < RELAY_COUNT; i++) {
        gpio_set_level(s_pins[i], level_for(false));
        s_state[i] = false;
        mask |= (1ULL << s_pins[i]);
    }

    /* 2) Después se configuran como salida */
    const gpio_config_t cfg = {
        .pin_bit_mask = mask,
        .mode         = GPIO_MODE_OUTPUT,
        .pull_up_en   = GPIO_PULLUP_DISABLE,
        .pull_down_en = GPIO_PULLDOWN_DISABLE,
        .intr_type    = GPIO_INTR_DISABLE,
    };
    esp_err_t err = gpio_config(&cfg);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "gpio_config: %s", esp_err_to_name(err));
        return err;
    }

    /* 3) Se reafirma el nivel por seguridad */
    for (int i = 0; i < RELAY_COUNT; i++) {
        gpio_set_level(s_pins[i], level_for(false));
    }
    ESP_LOGI(TAG, "Relés inicializados (todos apagados)");
    return ESP_OK;
}

esp_err_t relays_set(relay_id_t id, bool on)
{
    if (id >= RELAY_COUNT) {
        return ESP_ERR_INVALID_ARG;
    }
    esp_err_t err = gpio_set_level(s_pins[id], level_for(on));
    if (err == ESP_OK) {
        s_state[id] = on;
    } else {
        ESP_LOGE(TAG, "gpio_set_level(%d): %s", s_pins[id], esp_err_to_name(err));
    }
    return err;
}

bool relays_get(relay_id_t id)
{
    return (id < RELAY_COUNT) ? s_state[id] : false;
}

void relays_all_off(void)
{
    for (int i = 0; i < RELAY_COUNT; i++) {
        relays_set((relay_id_t)i, false);
    }
}
