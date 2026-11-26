/*
 * rgb.h - LED RGB por PWM (LEDC) con patrón fijo o parpadeante.
 */
#pragma once

#include <stdbool.h>
#include <stdint.h>
#include "esp_err.h"

typedef enum {
    RGB_OFF = 0,
    RGB_BLUE,          /* regando                          */
    RGB_RED_BLINK,     /* error de sensor o T >= alarma    */
    RGB_WHITE,         /* algún actuador en manual         */
    RGB_YELLOW,        /* sin Wi-Fi                        */
    RGB_PURPLE,        /* modo cultivo (rojo + azul)       */
    RGB_GREEN_DIM,     /* todo normal fuera del horario    */
} rgb_pattern_t;

esp_err_t     rgb_init(void);
void          rgb_set_pattern(rgb_pattern_t p);
rgb_pattern_t rgb_get_pattern(void);
const char   *rgb_pattern_name(rgb_pattern_t p);
