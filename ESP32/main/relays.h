/*
 * relays.h - Control de los relés (bomba, inyector, extractor).
 * El módulo de relés es activo en nivel BAJO.
 */
#pragma once

#include <stdbool.h>
#include "esp_err.h"

typedef enum {
    RELAY_PUMP = 0,
    RELAY_INJECTOR,
    RELAY_EXTRACTOR,
    RELAY_COUNT
} relay_id_t;

/* Deja los relés APAGADOS antes de configurar los pines como salida */
esp_err_t relays_init(void);
esp_err_t relays_set(relay_id_t id, bool on);
bool      relays_get(relay_id_t id);
void      relays_all_off(void);
