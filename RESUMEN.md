# Seed2Grow: resumen del proyecto

**Seed2Grow** es un **mini invernadero inteligente IoT** del curso *Internet de las Cosas* (UABC, FIAD, grupo 961). Mide el ambiente y la humedad del suelo, riega y ventila solo, y se puede vigilar y controlar desde una app Android (Bluetooth) y desde un dashboard web (Adafruit IO).

Los valores por defecto están ajustados para **germinar lentejas** (*Lens culinaris*).

**Integrantes:** Isidro Francisco Pérez Paz, Ángel Rey Rodríguez y Héctor Alfredo Vásquez Carpio.

| Parte | Carpeta | Tecnología | Versión |
|---|---|---|---|
| Firmware del controlador | `ESP32/` | C con ESP-IDF ≥ 5.3, FreeRTOS y NimBLE (sin Arduino) | `FW_VERSION` 1.2.0 |
| App móvil | `APP/` | Android, Kotlin con Jetpack Compose (Material 3) | 1.3.0 (versionCode 4) |
| Nube y dashboard | `ADAFRUIT_IO.md` | Adafruit IO por MQTT con TLS | 10 feeds |
| Diseño de la app | Figma "Seed2Grow · Rediseño" | 5 pantallas, modo claro y oscuro | – |

Tamaño aproximado: unas 4,500 líneas de C en el firmware y unas 5,000 líneas de Kotlin en la app.

```
          BLE (GATT, JSON)                 MQTT/TLS (Wi-Fi)
 App Android  ◄──────────────►  ESP32  ◄──────────────────►  Adafruit IO (dashboard web)
                                  │
       sensores (BME280, 5× FC-28, LDR) + relés (bomba, 2 ventiladores) + OLED + LED RGB
```

---

## 1. Hardware

### Componentes

| Componente | Cantidad | Uso | Conexión |
|---|---|---|---|
| **ESP32 DevKit (ESP-WROOM-32)**, flash de 4 MB | 1 | Controlador: Wi-Fi, BLE y toda la lógica | – |
| **BME280** (acepta BMP280) | 1 | Temperatura, humedad y presión del aire | I2C `0x76` |
| **FC-28** (humedad de suelo, salida analógica) | 5 | Humedad de cada zona de la charola | ADC1 |
| **Fotorresistencia** (módulo LDR con salida AO) | 1 | Nivel de luz (menos voltaje = más luz) | ADC1 |
| **Módulo de 4 relés**, activo en bajo | 1 (se usan 3 canales) | Encender la bomba y los ventiladores | GPIO |
| **Bomba de agua de 12 V** | 1 | Riego | Relé IN3 |
| **Ventilador inyector** (ventilador 1) | 1 | Mete aire fresco | Relé IN1 |
| **Ventilador extractor** (ventilador 2) | 1 | Saca aire caliente o húmedo | Relé IN2 |
| **Pantalla OLED SSD1306** 128×64 | 1 | Lecturas y estado sin necesidad del teléfono | I2C `0x3C` |
| **LED RGB** de cátodo común | 1 | Estado del sistema de un vistazo | PWM (LEDC) |
| Teléfono Android 8.0 o superior con BLE | 1 | App de monitoreo y control | Bluetooth LE |

Si se usa un **BMP280** en lugar del BME280, el firmware lo detecta por su chip ID y funciona igual, pero sin humedad del aire.

### Pines del ESP32

| GPIO | Función | Notas |
|---|---|---|
| 13 | Relé IN3 → bomba 12 V | activo en bajo |
| 18 | Relé IN1 → ventilador inyector | activo en bajo |
| 19 | Relé IN2 → ventilador extractor | activo en bajo |
| 21 / 22 | I2C SDA / SCL (400 kHz) | BME280 y OLED en el mismo bus |
| 25 / 26 / 27 | LED RGB R / G / B | PWM a 5 kHz |
| 36, 39, 32, 33, 35 | FC-28 #1 a #5 | ADC1 CH0, CH3, CH4, CH5, CH7 |
| 34 | Fotorresistencia | ADC1 CH6 |

- Todos los sensores analógicos van en **ADC1**, con atenuación de 12 dB, porque ADC2 no funciona con el Wi-Fi activo. Cada lectura es el promedio de 8 muestras.
- Los relés se ponen en "apagado" **antes** de configurar los pines como salida, para que no hagan clic al arrancar.
- Si no se instalan los 5 sensores de suelo, se quitan sus bits de `SOIL_SENSOR_ENABLED_MASK` en `config.h`.

---

## 2. Firmware ESP32 (`ESP32/`)

### Módulos (`ESP32/main/`)
| Archivo | Función |
|---|---|
| `config.h` | Todos los pines, umbrales por defecto, feeds y límites |
| `main.c` | Arranque y tarea que dibuja la OLED |
| `control.c` (el más grande) | Modos AUTO/MANUAL, lógica automática, seguridad y cola de órdenes |
| `sensors.c`, `bme280.c` | ADC, calibración y detección de sensores desconectados; driver BME280/BMP280 con la compensación oficial del datasheet |
| `relays.c`, `rgb.c`, `ssd1306.c` | Drivers de los relés, del LED y de la pantalla |
| `storage.c` | Guarda en NVS la configuración y las credenciales |
| `wifi_mqtt.c` | Wi-Fi con backoff (2 s a 2 min), hora por SNTP y cliente MQTT de Adafruit IO con límite de velocidad |
| `ble.c` | Servidor GATT NimBLE con 7 características JSON |
| `secrets.h` | Credenciales locales de Adafruit IO (está en `.gitignore`) |
| `secrets.example.h` | Plantilla vacía de `secrets.h` que sí va al repositorio; el firmware la usa si falta `secrets.h` |

- Flash de 4 MB con una partición de app de 3 MB. El binario compilado mide unos 1.15 MB.
- Compila con ESP-IDF 5.3 y 6.1. FreeRTOS a 1000 Hz.

### Arquitectura
- Tiene 5 tareas de FreeRTOS: `control` (núcleo 1), `display` (núcleo 1), `net`, `ble_notify` y `nimble_host` (núcleo 0). Un **mutex** protege el estado compartido.
- **Solo la tarea `control` toca los relés.** Las órdenes que llegan por BLE o MQTT se validan con la misma función `control_submit()` y se meten en una cola. Así las dos fuentes siguen las mismas reglas de seguridad.

### Lógica de control (ciclo de 2 s)

Valores por defecto, pensados para la germinación de lentejas. Todos se cambian desde la app (Ajustes) y quedan guardados en NVS.

| Función | Regla por defecto | Por qué |
|---|---|---|
| **Riego** | Si el promedio de suelo baja de **45 %**, riega **2 s** y espera **15 min** antes del siguiente | La lenteja se pudre si se encharca: riegos cortos y espaciados |
| **Extractor** | ON con T ≥ **27 °C** o HR ≥ **85 %**; OFF con T < 25.5 °C y HR < 78 % | 27 °C es el tope del óptimo; más de 85 % favorece hongos |
| **Inyector** | ON con T ≥ **29 °C**; OFF con T < 27.5 °C | Segunda etapa de enfriamiento |
| **Alarma** | LED rojo parpadeando con T ≥ **30 °C** | Arriba de 30 °C la germinación se frena |
| **Protección térmica** | Con T ≥ **34 °C** fuerza los dos ventiladores, aunque estén en manual (sale a 33 °C) | Cerca de 35 °C la germinación cae fuerte |
| **Renovación de aire** | Cada **20 min** enciende los dos ventiladores **60 s** | Aire fresco frecuente contra hongos |
| **Horario de luz** | **06:00 a 20:00** (14 h), hora de Tijuana | Luz que necesita la plántula al emerger |
| **Modo manual** | Cada actuador regresa solo a AUTO después de **30 min** | Que no se quede olvidado en manual |

- **Seguridad de la bomba:** nunca queda encendida indefinidamente. Todo riego tiene tiempo de fin, un `esp_timer` de respaldo y un límite absoluto de 60 s. El riego manual va de 1 a 10 s.
- **Arranque:** espera 3 ciclos antes del primer riego automático, para no regar con lecturas inestables.
- **Sin sensores válidos no riega.** Un FC-28 que lee pegado a 0 o a 4095 durante 10 s se marca como desconectado y no entra al promedio.
- **LED RGB por prioridad:** azul = regando, rojo parpadeando = error de sensor o temperatura de alarma, blanco = algún actuador en manual, amarillo = sin Wi-Fi, morado = horario de cultivo, verde tenue = todo normal fuera del horario.
- **OLED:** muestra lecturas, estado y modo de cada actuador, número de riegos y un renglón con los 5 sensores de suelo que se desplaza como letrero.

### Calibración de los sensores de suelo
- Por defecto: seco = 4095 y mojado = 1500 (valores crudos del ADC).
- Desde la app: "Calibrar seco" con los sensores en tierra seca y "Calibrar mojado" con los sensores en tierra bien mojada. Cada sensor guarda sus propios valores.
- En el aire el FC-28 lee 4095, igual que un sensor desconectado; por eso conviene calibrar "seco" en tierra seca real.

### Conectividad
- **BLE:** se anuncia como `Seed2Grow`, con servicio `7a1c0001-…`. Sus características son `datos`, `control`, `wifi`, `adafruit`, `config`, `comando` y `estado`. Los datos se notifican cada 2 s o al cambiar algo. Las de escritura piden emparejamiento con passkey (por defecto `123456`). La contraseña del Wi-Fi y la AIO key no se pueden leer por BLE.
- **Adafruit IO:** tiene exactamente 10 feeds dentro del grupo `seed2grow`, lo que se comprueba con un `_Static_assert` al compilar:
  - 4 de datos: `temperatura`, `humedad`, `luz` y `suelo-promedio`;
  - 3 de estado: `estado-bomba`, `estado-inyector` y `estado-extractor`;
  - 3 de control: `control-bomba`, `control-inyector` y `control-extractor`.

  Publica un feed de datos cada 6 s en rotación (cada feed se actualiza cada ~24 s) y los estados al cambiar y cada 2 min. Así se queda debajo del límite de 30 datos por minuto de la cuenta gratuita, con una ventana deslizante como respaldo. Al reconectarse no lee el último valor de los feeds de control, e ignora `control-bomba` durante los primeros 5 s, para no repetir riegos viejos.
- **Modo local:** sin credenciales, el sistema sigue funcionando completo de forma autónoma. Solo falta la hora, así que no entra el horario de cultivo.

---

## 3. App Android (`APP/`)

- **Stack:** Kotlin, Jetpack Compose (Material 3), MVVM (ViewModel, StateFlow y corrutinas), Navigation Compose y kotlinx.serialization. Usa la API BLE nativa de Android, sin librerías externas. minSdk 26 (Android 8.0), targetSdk 35, Java 17.
- **Paquete:** `mx.uabc.seed2grow`.
- **Diseño:** sigue el archivo de Figma "Seed2Grow · Rediseño". Tipografía Manrope (JetBrains Mono para direcciones MAC), paleta verde con un color por medición (temperatura naranja, humedad azul, presión morado, luz amarillo, suelo café). Tema **claro, oscuro o del sistema**, a elección en Ajustes.
- **Capa BLE (`ble/`):** escanea por nombre o UUID y pide un MTU de 517. Usa una **cola GATT** que hace una operación a la vez, con timeout de 6 s. Maneja el emparejamiento con PIN y reconecta sola con backoff de 2 a 30 s. Recuerda el último dispositivo y se conecta a él al abrir.
- **Datos (`data/`):** modelos JSON tolerantes a campos nuevos o alternativos, gracias a `@JsonNames` y a los valores por defecto. Valida la configuración con los mismos rangos que el firmware y guarda un historial de 10 minutos.

### Pantallas
| Pantalla | Qué muestra o hace |
|---|---|
| **Permisos** | Pide los permisos de Bluetooth y explica para qué son |
| **Conexión** | Invernadero actual con su señal, buscar invernaderos cercanos, conectar, desconectar u olvidar |
| **Panel** | Estado general ("Todo en orden" o el problema), temperatura, humedad, presión, luz, humedad de suelo por sensor, gráfica de los últimos 10 min y conectividad |
| **Control** | Inyector y extractor (Auto / Encendido / Apagado), bomba con "Regar N segundos", "Todo a automático" |
| **Ajustes** | Tema, Wi-Fi y Adafruit IO (con lectura de Wi-Fi por QR), todos los umbrales y tiempos, calibración del suelo y reinicio del ESP32 |
| **Acerca de** | Versión de la app y del firmware, datos del proyecto e integrantes |

- **Confirmación real:** después de una orden, Control muestra el estado que reporta el ESP32, no el valor que se mandó. Si el ESP32 rechaza la orden, el motivo aparece en un Snackbar.
- **QR del Wi-Fi:** `WifiQr.kt` lee las credenciales de un código QR con el escáner de Google ML Kit, sin pedir permiso de cámara.

### Permisos
- **Android 12 o superior:** solo "Dispositivos cercanos" (`BLUETOOTH_SCAN` con `neverForLocation` y `BLUETOOTH_CONNECT`). No pide ubicación.
- **Android 11 o anterior:** pide **ubicación** y que esté encendida, porque esas versiones de Android la exigen para buscar dispositivos Bluetooth. La app no lee ni guarda la ubicación.

---

## 4. Guía de Adafruit IO (`ADAFRUIT_IO.md`)

Explica paso a paso cómo:
1. crear la cuenta y obtener la AIO Key;
2. crear los 10 feeds;
3. cargar las credenciales en el ESP32, por `secrets.h` o desde la app;
4. armar y acomodar el dashboard (gauges, gráficas, indicators, toggles y botones);
5. comprobar que todo funciona, conocer los límites de la cuenta gratuita y resolver problemas.

Lo que no cabe en los 10 feeds solo se ve y se controla desde la app por BLE: la presión, cada sensor de suelo por separado, los modos AUTO/MANUAL y "Todo a automático".

---

## 5. Cómo compilar

- **Firmware:** `idf.py set-target esp32 && idf.py build && idf.py -p /dev/ttyUSB0 flash monitor`. Necesita ESP-IDF 5.3 o superior.
- **App:** se abre la carpeta `APP` en Android Studio (Ladybug o más nuevo, con JDK 17 y SDK 35) y se ejecuta en un **teléfono físico**, porque el emulador no tiene Bluetooth. Sin el ESP32, se puede simular con nRF Connect.

---

## 6. Observaciones

- La documentación está al día con el código: `ESP32/README.md` (v1.2.0, 10 feeds, valores para lentejas), `APP/README.md` (v1.3.0, pantallas, diseño de Figma, QR y tema) y `ADAFRUIT_IO.md`.
- El PIN BLE por defecto (`123456`) debería cambiarse en `config.h` antes de usar el invernadero fuera del salón.
- El directorio no es un repositorio git, aunque tiene un `.gitignore` que ya excluye `secrets.h`, `build/` y `sdkconfig`.
