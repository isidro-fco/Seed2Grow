/*
 * ble.h - Servidor GATT BLE (NimBLE) de Seed2Grow.
 */
#pragma once

#include <stdbool.h>
#include "esp_err.h"

esp_err_t ble_init(void);
bool      ble_is_connected(void);
/* Pide enviar "datos" de inmediato (cambio de actuador) */
void      ble_notify_data_now(void);
/* Pide enviar "estado" de inmediato (cambio de red) */
void      ble_notify_status_now(void);
