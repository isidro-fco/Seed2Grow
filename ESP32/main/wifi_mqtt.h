/*
 * wifi_mqtt.h - Wi-Fi estación + SNTP + cliente MQTT para Adafruit IO.
 * El control automático nunca depende de este módulo.
 */
#pragma once

#include <stdbool.h>
#include <stdint.h>
#include "esp_err.h"

typedef struct {
    bool     wifi_configured;
    bool     wifi_connected;
    char     ssid[33];
    char     ip[16];
    int8_t   rssi;
    bool     mqtt_configured;
    char     aio_user[64];      /* usuario de Adafruit IO en uso (nunca la key) */
    bool     mqtt_connected;
    uint32_t mqtt_published;    /* publicaciones aceptadas por el cliente */
    uint32_t mqtt_confirmed;    /* PUBACK recibidos (QoS 1)               */
    uint32_t mqtt_failed;
    uint32_t mqtt_received;     /* órdenes recibidas                       */
} net_status_t;

typedef void (*net_status_cb_t)(void);

esp_err_t wifi_mqtt_init(void);

/* Guarda credenciales en NVS y reconecta sin reiniciar */
esp_err_t wifi_mqtt_set_wifi(const char *ssid, const char *pass);
esp_err_t wifi_mqtt_set_aio(const char *user, const char *key);

/* Lo llama control cuando cambia algún actuador o modo */
void wifi_mqtt_notify_state_change(void);

void wifi_mqtt_get_status(net_status_t *out);
bool wifi_mqtt_is_wifi_connected(void);
bool wifi_mqtt_is_mqtt_connected(void);

/* Callback cuando cambia el estado de Wi-Fi o MQTT (para BLE "estado") */
void wifi_mqtt_register_status_cb(net_status_cb_t cb);
