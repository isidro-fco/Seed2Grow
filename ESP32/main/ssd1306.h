/*
 * ssd1306.h - Driver mínimo para OLED SSD1306 128x64 por I2C.
 * Fuente de 5x7 (celdas de 6x8): 21 columnas x 8 renglones. Solo ASCII.
 */
#pragma once

#include <stdbool.h>
#include <stdint.h>
#include "esp_err.h"
#include "driver/i2c_master.h"

#define SSD1306_WIDTH   128
#define SSD1306_HEIGHT  64
#define SSD1306_PAGES   (SSD1306_HEIGHT / 8)
#define SSD1306_COLS    (SSD1306_WIDTH / 6)    /* 21 caracteres por renglón */

esp_err_t ssd1306_init(i2c_master_bus_handle_t bus, uint8_t addr);
esp_err_t ssd1306_reinit(void);
bool      ssd1306_is_ready(void);
void      ssd1306_clear(void);
/* x en píxeles, line = renglón de 8 píxeles (0..7) */
void      ssd1306_draw_string(int x, int line, const char *s);
/* Dibuja un renglón completo invertido (texto oscuro sobre fondo claro) */
void      ssd1306_invert_line(int line);
/* Borra un solo renglón del framebuffer */
void      ssd1306_clear_line(int line);
esp_err_t ssd1306_flush(void);
/* Envía a la OLED solo un renglón (128 bytes); sirve para animaciones */
esp_err_t ssd1306_flush_line(int line);
