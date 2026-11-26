/*
 * secrets.example.h - PLANTILLA de las credenciales de Adafruit IO.
 *
 * Este archivo SÍ se sube al repositorio y no contiene datos reales.
 *
 * Para usar tus credenciales:
 *   1. Copia este archivo como secrets.h (en esta misma carpeta):
 *        cp main/secrets.example.h main/secrets.h
 *   2. Llena AIO_DEFAULT_USER y AIO_DEFAULT_KEY en secrets.h.
 *   3. Recompila y flashea.
 *
 * secrets.h está en .gitignore: NUNCA lo subas.
 *
 * Si no existe secrets.h, el firmware compila con esta plantilla (credenciales
 * vacías): el ESP32 funciona en modo local y las credenciales se pueden
 * guardar desde la app (Ajustes → Conexión a internet). Las guardadas desde
 * la app (NVS) siempre tienen prioridad sobre las de secrets.h.
 */
#pragma once

/* Ejemplo de formato:
 *   #define AIO_DEFAULT_USER   "mi_usuario"
 *   #define AIO_DEFAULT_KEY    "aio_AbCdEfGhIjKlMnOpQrStUvWxYz12"
 */
#define AIO_DEFAULT_USER   ""   /* tu Username de Adafruit IO */
#define AIO_DEFAULT_KEY    ""   /* tu Active Key (aio_xxxxxxxx...) */
