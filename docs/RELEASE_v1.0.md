# Seed2Grow v1.0

Entrega final del mini invernadero inteligente IoT.

## Incluye

- **Firmware ESP32 1.2.0** (ESP-IDF, FreeRTOS, NimBLE): control automático de riego y ventilación ajustado para germinar lentejas, modos AUTO/MANUAL por actuador, protección térmica, renovación de aire, horario de luz, pantalla OLED y LED RGB de estado.
- **App Android 1.3.0** (Kotlin + Jetpack Compose): conexión BLE con emparejamiento, panel con lecturas y gráfica de 10 min, control de bomba y ventiladores, ajustes de todos los umbrales, calibración del suelo, Wi-Fi por QR y tema claro u oscuro.
- **Adafruit IO:** 10 feeds por MQTT/TLS y guía del dashboard.
- **Documentación:** README con instrucciones de compilación, diagramas de arquitectura y de conexiones, y manejo de secretos con `secrets.example.h`.

## Archivos para adjuntar al release

- `app-debug.apk`: se genera en Android Studio con *Build → Build APK(s)* y queda en `APP/app/build/outputs/apk/debug/`.
- `seed2grow.bin` (opcional): firmware compilado, en `ESP32/build/`.

## Video demo

[Ver en Google Drive](https://drive.google.com/file/d/1LGIG6saci_ft0pddXYaySfNVvi8sIEla/view?usp=drive_link)
