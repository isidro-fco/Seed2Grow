# Seed2Grow

**Mini invernadero inteligente IoT.** Mide la temperatura, la humedad, la presión, la luz y la humedad del suelo; riega y ventila solo; y se vigila y controla desde una **app Android por Bluetooth** y desde un **dashboard web en Adafruit IO**.

Proyecto de la materia *Internet de las Cosas* · UABC · FIAD · Grupo 961.

**Integrantes:** Isidro Francisco Pérez Paz · Ángel Rey Rodríguez · Héctor Alfredo Vásquez Carpio

> 🎥 **Video demo:** [Ver en Google Drive](https://drive.google.com/file/d/1LGIG6saci_ft0pddXYaySfNVvi8sIEla/view?usp=drive_link)

---

## Contenido del repositorio

| Carpeta / archivo | Qué es |
|---|---|
| [`ESP32/`](ESP32/) | Firmware del controlador en C (ESP-IDF, FreeRTOS, NimBLE). Ver [`ESP32/README.md`](ESP32/README.md). |
| [`APP/`](APP/) | App Android en Kotlin con Jetpack Compose. Ver [`APP/README.md`](APP/README.md). |
| [`ADAFRUIT_IO.md`](ADAFRUIT_IO.md) | Guía para crear la cuenta, los 10 feeds y el dashboard de Adafruit IO. |
| [`RESUMEN.md`](RESUMEN.md) | Resumen técnico completo: hardware, lógica de control, app y nube. |
| [`docs/`](docs/) | Diagramas de arquitectura y de conexiones. |

| Componente | Versión |
|---|---|
| Firmware ESP32 | 1.2.0 |
| App Android | 1.3.0 |

---

## Arquitectura

![Arquitectura de Seed2Grow](docs/arquitectura.svg)

- **App ↔ ESP32:** Bluetooth Low Energy (GATT) con mensajes JSON. Las escrituras piden emparejamiento con PIN.
- **ESP32 ↔ Adafruit IO:** MQTT con TLS por Wi-Fi. Usa exactamente 10 feeds (límite de la cuenta gratuita).
- **Sin Internet** el invernadero sigue funcionando completo en modo local.

## Hardware

![Conexiones del ESP32](docs/conexiones.svg)

| Componente | Cant. | Uso |
|---|---|---|
| ESP32 DevKit (ESP-WROOM-32), flash de 4 MB | 1 | Controlador: Wi-Fi, BLE y lógica |
| BME280 (acepta BMP280) | 1 | Temperatura, humedad y presión (I2C `0x76`) |
| FC-28, sensor de humedad de suelo | 5 | Humedad de cada zona (ADC1) |
| Fotorresistencia (módulo con salida AO) | 1 | Nivel de luz (ADC1) |
| Módulo de 4 relés, activo en bajo | 1 | Bomba y ventiladores (se usan 3 canales) |
| Bomba de agua de 12 V | 1 | Riego |
| Ventiladores (inyector y extractor) | 2 | Meter aire fresco y sacar aire caliente o húmedo |
| Pantalla OLED SSD1306 128×64 | 1 | Lecturas y estado (I2C `0x3C`) |
| LED RGB de cátodo común | 1 | Estado del sistema |
| Teléfono Android 8.0+ con Bluetooth LE | 1 | App |

## Cómo funciona

Cada 2 s el ESP32 lee los sensores y decide. Los valores por defecto están ajustados para **germinar lentejas** y se pueden cambiar desde la app:

| Función | Regla por defecto |
|---|---|
| Riego | Si el suelo baja de 45 %, riega 2 s y espera 15 min |
| Extractor | Enciende con T ≥ 27 °C o HR ≥ 85 % |
| Inyector | Enciende con T ≥ 29 °C |
| Renovación de aire | Cada 20 min, los dos ventiladores durante 60 s |
| Protección | Con T ≥ 34 °C fuerza los dos ventiladores |
| Horario de luz | 06:00 a 20:00 (hora de Tijuana) |

Cada actuador puede estar en **AUTO** o **MANUAL**, y regresa solo a AUTO después de 30 min. La bomba nunca queda encendida indefinidamente (límite absoluto de 60 s).

---

## Compilar y ejecutar

### 1. Credenciales (secretos)

Las llaves **no están en el repositorio**. El archivo real `ESP32/main/secrets.h` está en `.gitignore`; en su lugar se incluye la plantilla [`ESP32/main/secrets.example.h`](ESP32/main/secrets.example.h).

```bash
cp ESP32/main/secrets.example.h ESP32/main/secrets.h
# edita secrets.h y pon tu usuario y tu AIO key de Adafruit IO
```

Es opcional: si no existe `secrets.h`, el firmware compila con la plantilla vacía y las credenciales (Wi-Fi y Adafruit IO) se configuran desde la app, en *Ajustes → Conexión a internet*. Se guardan en la memoria NVS del ESP32 y nunca se pueden leer de vuelta por Bluetooth.

### 2. Firmware ESP32

Requisitos: [ESP-IDF](https://docs.espressif.com/projects/esp-idf/) 5.3 o superior (probado con 5.3 y 6.1).

```bash
cd ESP32
. ~/esp/esp-idf/export.sh          # cargar el entorno de ESP-IDF
idf.py set-target esp32
idf.py build
idf.py -p /dev/ttyUSB0 flash monitor   # cambia el puerto según tu sistema
```

Detalles de pines, BLE, calibración y solución de problemas en [`ESP32/README.md`](ESP32/README.md).

### 3. App Android

Requisitos: Android Studio Ladybug (2024.2) o más nuevo, con JDK 17 y SDK 35.

1. *File → Open…* y elige la carpeta `APP`.
2. Espera a que sincronice Gradle.
3. Conecta un **teléfono físico** con depuración USB y presiona ▶ *Run*. El emulador no tiene Bluetooth.

También se puede instalar el APK de la sección [Releases](https://github.com/isidro-fco/Seed2Grow/releases) del repositorio.

Detalles en [`APP/README.md`](APP/README.md) (incluye cómo probar la app sin el ESP32 usando nRF Connect).

### 4. Adafruit IO (opcional)

Sigue [`ADAFRUIT_IO.md`](ADAFRUIT_IO.md) para crear el grupo `Seed2Grow`, los 10 feeds y el dashboard.

### 5. Primera puesta en marcha

1. Enciende el ESP32. Sin credenciales arranca en modo local (LED amarillo: sin Wi-Fi).
2. Abre la app, concede los permisos de Bluetooth y toca **Buscar invernaderos**.
3. Conéctate a **Seed2Grow**. Al pedir el PIN, escribe `123456` (cámbialo en `BLE_PASSKEY` de `ESP32/main/config.h`).
4. En *Ajustes → Conexión a internet → Modificar conexión* guarda el Wi-Fi (se puede leer de un QR) y, si quieres, las credenciales de Adafruit IO.
5. El Panel muestra las lecturas en tiempo real y Control permite regar y manejar los ventiladores.
