# Seed2Grow: mini invernadero inteligente IoT

Firmware en C (versión **1.2.0**) para **ESP32 (ESP-WROOM-32)** con **ESP-IDF ≥ 5.3**. No usa Arduino.
Usa las APIs nuevas: `driver/i2c_master.h`, `esp_adc/adc_oneshot.h`, `driver/ledc.h` y NimBLE.

Verificado: compila sin warnings con **ESP-IDF v5.3** y con **ESP-IDF v6.1**.

---

## 1. Hardware y pines

| GPIO | Función | Notas |
|---|---|---|
| 13 | Relé IN3 → bomba 12 V | activo en BAJO |
| 18 | Relé IN1 → ventilador 1 **INYECTOR** (mete aire) | activo en BAJO |
| 19 | Relé IN2 → ventilador 2 **EXTRACTOR** (saca aire) | activo en BAJO |
| 21 / 22 | I2C SDA / SCL | BME280 en `0x76`, OLED SSD1306 en `0x3C` |
| 25 / 26 / 27 | LED RGB R / G / B (LEDC) | cátodo común (`RGB_COMMON_ANODE` en `config.h`) |
| 36 (ADC1_CH0) | FC-28 #1 | |
| 39 (ADC1_CH3) | FC-28 #2 | |
| 32 (ADC1_CH4) | FC-28 #3 | |
| 33 (ADC1_CH5) | FC-28 #4 | |
| 35 (ADC1_CH7) | FC-28 #5 | |
| 34 (ADC1_CH6) | Fotorresistencia (AO) | menos voltaje = más luz |

Solo se usa ADC1, con atenuación de 12 dB, porque ADC2 no funciona con el Wi-Fi activo.

> Los relés se escriben en `1` (apagado) **antes** de configurar los pines como salida.
> Mientras el bootloader corre (antes de `app_main`), los pines todavía están como entradas.
> Si tu módulo de relés hace clic al arrancar, agrega una resistencia pull-up de 10 kΩ a 3.3 V en IN1–IN3.

Si no instalas los 5 sensores de suelo, quita sus bits de `SOIL_SENSOR_ENABLED_MASK` en `config.h`.
Así no marcan "desconectado" y el LED no se queda en rojo.

---

## 2. Estructura del proyecto

```
Seed2Grow/
├── CMakeLists.txt          proyecto
├── sdkconfig.defaults      NimBLE, coexistencia, 4 MB, TLS…
├── partitions.csv          app de 3 MB (equivalente a huge_app)
├── README.md
└── main/
    ├── CMakeLists.txt
    ├── idf_component.yml   mqtt + cjson solo para IDF >= 6.0
    ├── config.h            TODOS los pines y valores por defecto
    ├── main.c / (pantalla) arranque y tarea de la OLED
    ├── relays.c/.h         relés activos en bajo
    ├── bme280.c/.h         driver BME280/BMP280 con compensación oficial
    ├── ssd1306.c/.h        driver OLED + fuente 5x7
    ├── sensors.c/.h        ADC1, FC-28, fotorresistencia, detección de desconexión
    ├── rgb.c/.h            LED RGB con patrones y parpadeo
    ├── control.c/.h        modos AUTO/MANUAL, lógica automática, cola de órdenes
    ├── storage.c/.h        NVS (configuración y credenciales)
    ├── secrets.example.h   plantilla de credenciales de Adafruit IO (se sube a git)
    ├── secrets.h           tus credenciales reales (en .gitignore; cópialo de la plantilla)
    ├── wifi_mqtt.c/.h      Wi-Fi, SNTP, Adafruit IO
    └── ble.c/.h            servidor GATT NimBLE
```

### Tareas de FreeRTOS

| Tarea | Prio | Core | Qué hace |
|---|---|---|---|
| `control` | 6 | 1 | Lee sensores cada 2 s, aplica la lógica y atiende la **cola de órdenes**. Es la única que decide el estado de los relés. |
| `display` | 2 | 1 | Dibuja la OLED cada 2 s, o de inmediato cuando cambia un actuador. Cada 50 ms avanza el letrero de los sensores de suelo (solo envía ese renglón). |
| `net` | 4 | 0 | Wi-Fi con backoff, SNTP, MQTT y publicación con límite de velocidad. |
| `ble_notify` | 3 | 0 | Envía las notificaciones `datos` (cada 2 s o al cambiar algo) y `estado`. |
| `nimble_host` | – | 0 | Pila BLE. |

Un **mutex** protege el estado compartido (lecturas, actuadores y configuración).
Los callbacks de MQTT y BLE **no tocan GPIO**: validan la orden con `control_submit()` y la envían por una **cola** a la tarea `control`.
`control_submit()` es la **misma función** para BLE y para Adafruit IO, así que las dos fuentes siguen las mismas reglas de seguridad.

---

## 3. Compilar y flashear

```bash
# 1. Cargar el entorno de ESP-IDF (5.3 o superior)
. ~/esp/esp-idf/export.sh

# 2. Desde la carpeta del proyecto
cd Seed2Grow
idf.py set-target esp32      # solo la primera vez
idf.py build

# 3. Flashear y abrir el monitor (cambia el puerto según tu sistema)
idf.py -p /dev/ttyUSB0 flash monitor
```

* Si cambias `sdkconfig.defaults`, borra `sdkconfig` (o ejecuta `idf.py fullclean`) para que se apliquen los cambios.
* Con ESP-IDF ≥ 6.0, la primera compilación descarga `espressif/mqtt` y `espressif/cjson` del Component Manager, así que necesita Internet.
* Para borrar toda la configuración guardada (umbrales, Wi-Fi, AIO y vínculos BLE): `idf.py -p /dev/ttyUSB0 erase-flash`.

### Primera puesta en marcha

1. Al arrancar sin credenciales, el sistema funciona en **modo local**: control automático completo, OLED y LED amarillo (sin Wi-Fi).
2. Conéctate por BLE a **"Seed2Grow"** con la app Seed2Grow (carpeta `../APP`), o con nRF Connect o LightBlue.
3. En la app: *Ajustes → Conexión a internet → Modificar conexión* (también lee el QR del Wi-Fi). A mano: escribe en `wifi` el JSON `{"ssid":"MiRed","pass":"MiClave"}`. El teléfono pedirá emparejar: el passkey por defecto es **123456**. Cámbialo en `BLE_PASSKEY` (`config.h`).
4. Escribe en `adafruit` el JSON `{"user":"tu_usuario","key":"aio_xxxxxxxx"}`.
5. Lee `estado` para confirmar `"wifi":"conectado"` y `"mqtt":"conectado"`.

---

## 4. Lógica de control

### Modos

* Cada actuador (bomba, inyector y extractor) tiene su propio modo, **AUTO** o **MANUAL**.
* **Ventiladores en MANUAL:** ON u OFF cuando el usuario quiera.
* **Bomba en MANUAL:** solo acepta "regar N segundos". N va de 1 a `riego_manual_max_s` (por defecto 10 s). La bomba **nunca** queda encendida indefinidamente:
  * todo riego tiene un tiempo de fin, que revisa la tarea de control;
  * un `esp_timer` de respaldo apaga el relé directamente 300 ms después si algo falla;
  * hay un límite absoluto de 60 s (`PUMP_HARD_LIMIT_MS`).
* Un riego manual hecho desde AUTO deja la bomba en MANUAL solo durante ese riego y luego la regresa a AUTO.
* La acción `off` de la bomba detiene el riego y la deja en MANUAL. Así se desactiva el riego automático hasta `auto` o hasta que se cumpla el tiempo de regreso.
* **Regreso automático a AUTO:** un actuador en MANUAL vuelve a AUTO después de `manual_min` (por defecto 30 min).
* **Protección (todos los modos):** con T ≥ 34 °C (`seguridad_t`), inyector y extractor se encienden aunque estén en manual apagado. El evento queda en el log. La protección se desactiva con T < 33 °C (1 °C de histéresis).

### Automático (ciclo de 2 s)

Los valores por defecto están ajustados para **germinar lentejas** (*Lens culinaris*): óptimo de 23–27 °C, la germinación se frena arriba de 30 °C y cae fuerte cerca de 35 °C; la semilla se pudre si se encharca y más de 85 % de humedad favorece hongos. Todos se cambian por BLE (o desde *Ajustes* en la app) y quedan en NVS.

| Función | Enciende | Apaga |
|---|---|---|
| Riego | promedio de suelo < 45 % → bomba por 2000 ms máx. | por tiempo; luego espera 15 min entre riegos |
| Extractor | T ≥ 27 °C **o** HR ≥ 85 % | T < 25.5 °C **y** HR < 78 % |
| Inyector | T ≥ 29 °C | T < 27.5 °C |
| Renovación de aire | cada 20 min, los dos durante 60 s | configurable o desactivable |
| Alarma (LED rojo) | T ≥ 30 °C | T < 30 °C |
| Protección | T ≥ 34 °C, fuerza los dos ventiladores | T < 33 °C |

* El promedio de suelo solo usa los sensores **válidos**. Una lectura pegada a 0 o a 4095 se excluye de inmediato. Si sigue así 5 ciclos (10 s), el sensor se marca como **desconectado** en el log y en la OLED (`--`).
* Si no hay ningún sensor válido, **no se riega** (es la opción segura).
* El primer riego automático espera 3 ciclos después del arranque para que las lecturas se estabilicen.

### Horario de luz

* Va de 06:00 a 20:00 (14 h de luz, lo que necesita la plántula al emerger), hora de Tijuana (`PST8PDT,M3.2.0,M11.1.0`, con horario de verano automático por SNTP).
* El log registra cada inicio y fin con la hora exacta. Al terminar el horario también registra **cuánto tiempo estuvo realmente el LED en morado**, que sirve para la métrica de horas de luz:

```
I (…) control: LUZ: INICIO del horario de cultivo a las 06:00:01
I (…) control: LUZ: FIN del horario de cultivo a las 20:00:01. Duración 14h00m; LED en morado 13h52m
```

* Sin hora sincronizada (sin Internet desde el arranque) no se activa el modo cultivo.

### LED RGB (prioridad de mayor a menor)

| Color | Significado |
|---|---|
| 🔵 Azul | regando |
| 🔴 Rojo parpadeando | error de sensor (BME280, suelo desconectado o luz) o T ≥ 30 °C (`alarma_t`) |
| ⚪ Blanco | algún actuador en MANUAL |
| 🟡 Amarillo | sin Wi-Fi |
| 🟣 Morado | modo cultivo (rojo + azul), 06:00–20:00 |
| 🟢 Verde tenue | todo normal fuera del horario de luz |

### Pantalla OLED (21 × 8 caracteres)

```
WiFi:OK MQTT:OK BLE:C      conectividad (BLE: C = cliente conectado)
T:25.3C H:55% P:1013       BME280 (H:--% si es BMP280)
Luz: 75% Suelo: 43%        luz y promedio de suelo
S1: 45%   S2: 50%   S3: -- … letrero que se desplaza con los 5 FC-28 (-- = desconectado)
INY:ON  A EXT:OFF M        estado y modo (A/M) de los ventiladores
BOMBA:OFF A riegos:3       bomba (al regar muestra los segundos restantes)
Ult. riego: 12 min
07:42 MODO CULTIVO         reloj, o una alerta en video inverso
```

---

## 5. Calibración de los sensores de suelo (FC-28)

El FC-28 da **más voltaje cuanto más seca está la tierra**. El % se calcula así:

```
% = (seco - crudo) * 100 / (seco - mojado)      (limitado a 0..100)
```

Los valores por defecto son seco = 4095 y mojado = 1500. Para calibrar:

1. **Seco:** saca los 5 sensores y sécalos, o clávalos en tierra completamente seca. Escribe `calibrar_seco` en la característica `comando`.
2. **Mojado:** mételos en tierra recién regada hasta saturar, o en un vaso con agua, hasta la línea de las pistas. Escribe `calibrar_mojado`.
3. Lee `config`: verás `cal_seco` y `cal_mojado` con los valores guardados en NVS.

* Cada calibración promedia 32 lecturas por sensor.
* Se rechaza la calibración de un sensor si `seco − mojado < 100`. El log indica cuál falló.
* También puedes escribir los valores a mano, por ejemplo `{"cal_seco":[3500,3480,3520,3490,3510],"cal_mojado":[1400,1450,1420,1500,1380]}` en `config`.
* Consejo: en el aire el FC-28 suele leer 4095, lo mismo que un sensor desconectado. Calibra "seco" en tierra seca real (por ejemplo, unos 3300) y no en el aire.

---

## 6. BLE (NimBLE)

* **Nombre:** `Seed2Grow`.
* **Servicio:** `7a1c0001-5e2d-4b6a-9f3e-53656564324f`.
* Todos los valores son JSON en UTF-8.
* **Importante:** pide un **MTU de 512 o más** desde la app (la app Seed2Grow pide 517). Los JSON de `datos` y `config` miden unos 350–450 bytes. Las lecturas largas funcionan con cualquier MTU, pero una notificación se recorta a MTU − 3.
* Las características marcadas con 🔒 piden emparejamiento con passkey fijo (`BLE_PASSKEY`, por defecto `123456`) con MITM y bonding. La contraseña del Wi-Fi y la AIO key **no se pueden leer** por BLE.

| UUID | Nombre | Props | 🔒 |
|---|---|---|---|
| `7a1c0002-…` | datos | read, notify | – |
| `7a1c0003-…` | control | write | 🔒 |
| `7a1c0004-…` | wifi | write | 🔒 |
| `7a1c0005-…` | adafruit | write | 🔒 |
| `7a1c0006-…` | config | read, write | 🔒 |
| `7a1c0007-…` | comando | write | 🔒 |
| `7a1c0008-…` | estado | read, notify | – |

(Todos terminan en `-5e2d-4b6a-9f3e-53656564324f`. Cada característica incluye un descriptor 0x2901 con su nombre.)

### 6.1 `datos` (read + notify)

Se envía cada 2 s mientras haya un cliente suscrito, y de inmediato cuando cambia un actuador o un modo.

```json
{
  "temp": 25.3, "pres": 1013.2, "hum": 55.1, "luz": 75,
  "suelo": [45, 50, null, 40, 38], "suelo_prom": 43,
  "bomba":     {"on": false, "modo": "AUTO"},
  "inyector":  {"on": true,  "modo": "MANUAL"},
  "extractor": {"on": true,  "modo": "AUTO"},
  "min_riego": 12, "riegos": 3, "regando_ms": 0,
  "proteccion": false, "renovacion": false, "cultivo": true, "error_sensor": false
}
```

* `null` significa que no hay dato: sensor desconectado, BME280 caído o humedad no disponible en un BMP280.
* `min_riego` vale `null` si todavía no se ha regado.

### 6.2 `control` (write) 🔒

```json
{"actuador":"bomba","accion":"regar","segundos":3}
{"actuador":"bomba","accion":"off"}
{"actuador":"bomba","accion":"auto"}
{"actuador":"inyector","accion":"on"}
{"actuador":"extractor","accion":"off"}
{"actuador":"extractor","accion":"auto"}
{"actuador":"todos","accion":"auto"}
```

* Bomba: acepta `regar` (con `segundos` de 1 a `riego_manual_max_s`), `off` (detener y pasar a MANUAL) y `auto`. **No acepta `on`.**
* Inyector y extractor: aceptan `on`, `off` y `auto`.
* Todos: solo acepta `auto`.

### 6.3 `wifi` (write) 🔒

```json
{"ssid":"MiRed","pass":"MiClave123"}
```

Se guarda en NVS y el ESP32 se reconecta **sin reiniciar**. Para una red abierta deja `"pass":""`.

### 6.4 `adafruit` (write) 🔒

```json
{"user":"mi_usuario","key":"aio_AbCdEf123456"}
```

Se guarda en NVS y el cliente MQTT se reinicia.

### 6.5 `config` (read + write) 🔒

Se puede escribir **un subconjunto** de campos. Los que no aparecen no cambian.

```json
{
  "umbral_suelo": 45,          "riego_ms": 2000,
  "riego_manual_max_s": 10,    "espera_riego_s": 900,
  "ext_on_t": 27.0, "ext_off_t": 25.5, "ext_on_h": 85.0, "ext_off_h": 78.0,
  "iny_on_t": 29.0, "iny_off_t": 27.5,
  "seguridad_t": 34.0, "alarma_t": 30.0,
  "renov_on": true, "renov_int_min": 20, "renov_dur_s": 60,
  "luz_inicio": "06:00", "luz_fin": "20:00",
  "manual_min": 30,
  "cal_seco":   [4095, 4095, 4095, 4095, 4095],
  "cal_mojado": [1500, 1500, 1500, 1500, 1500]
}
```

Validaciones:
* los umbrales de apagado deben ser menores que los de encendido;
* `renov_dur_s` debe ser menor que el intervalo;
* `luz_inicio` debe ser distinto de `luz_fin` (puede cruzar la medianoche, por ejemplo de 20:00 a 08:00);
* `cal_seco` debe superar a `cal_mojado` por al menos 100.

### 6.6 `comando` (write) 🔒

Acepta texto plano (`reiniciar`, `calibrar_seco`, `calibrar_mojado`) o el JSON `{"comando":"reiniciar"}`.

### 6.7 `estado` (read + notify)

```json
{
  "wifi": "conectado", "ssid": "MiRed", "ip": "192.168.1.50", "rssi": -61,
  "mqtt": "conectado", "mqtt_pub": 120, "mqtt_ack": 119,
  "fw": "1.2.0", "uptime_s": 3600,
  "ok": "control: orden aceptada"
}
```

* `wifi` y `mqtt` pueden valer `conectado`, `desconectado` o `sin_config`.
* Después de cada escritura aparece durante 30 s `"ok"` o **`"error"`** con el motivo. Si estás suscrito, llega como notificación. Ejemplo:
  `{"error":"control: segundos debe estar entre 1 y 10", …}`

---

## 7. Adafruit IO

* **Conexión:** `mqtts://io.adafruit.com:8883` con TLS. Valida el certificado con el bundle de ESP-IDF.
* Para usar `1883` sin TLS pon `AIO_USE_TLS 0` en `config.h`.
* Usuario = AIO username, contraseña = AIO key.

### 7.1 Los 10 feeds

La cuenta gratuita permite **10 feeds**, y el firmware usa exactamente 10 (lo comprueba un `_Static_assert` al compilar). Van dentro del grupo **`Seed2Grow`**, por eso su key lleva el prefijo `seed2grow.` (`AIO_GROUP_PREFIX` en `config.h`).

| Feed | Dirección | Valor | Frecuencia |
|---|---|---|---|
| `temperatura` | ESP32 → AIO | °C, ej. `25.3` | ~24 s (rotación) |
| `humedad` | ESP32 → AIO | %HR | ~24 s (rotación) |
| `luz` | ESP32 → AIO | 0–100 % | ~24 s (rotación) |
| `suelo-promedio` | ESP32 → AIO | 0–100 % | ~24 s (rotación) |
| `estado-bomba` | ESP32 → AIO | `ON` / `OFF` | al cambiar + cada 120 s |
| `estado-inyector` | ESP32 → AIO | `ON` / `OFF` | al cambiar + cada 120 s |
| `estado-extractor` | ESP32 → AIO | `ON` / `OFF` | al cambiar + cada 120 s |
| `control-bomba` | AIO → ESP32 | número N = regar N s (`0` se ignora) | – |
| `control-inyector` | AIO → ESP32 | `ON` / `OFF` / `AUTO` | – |
| `control-extractor` | AIO → ESP32 | `ON` / `OFF` / `AUTO` | – |

**Solo por la app (BLE):** la presión, cada sensor de suelo por separado, el modo AUTO/MANUAL de cada actuador y "Todo a automático".

* Los feeds de **control** y de **estado** son distintos, así que el ESP32 nunca recibe sus propias publicaciones.
* Los feeds de control funcionan **solo como eventos**: el ESP32 actúa cuando presionas un botón o mueves un toggle. Al reconectarse **no** pide su último valor (`/get`):
  * `control-bomba`: se repetiría un riego viejo. Además se ignora cualquier `control-bomba` que llegue en los primeros 5 s.
  * `control-inyector` / `control-extractor`: el toggle guarda el último ON/OFF; pedirlo volvería a poner el ventilador en MANUAL aunque ya hubiera regresado solo a AUTO.
* Un corte de Wi-Fi no cambia nada: el estado vive en el ESP32 y se publica en los feeds `estado-*` en cuanto se reconecta.

### 7.2 Dashboard

La guía paso a paso (crear el grupo y los feeds, cargar credenciales, armar y acomodar el dashboard, probar y resolver problemas) está en **[`../ADAFRUIT_IO.md`](../ADAFRUIT_IO.md)**. En resumen usa 4 Gauge, 2 Line Chart, 3 Indicator, 2 Momentary Button para el riego y 2 Toggle + 2 Momentary Button (`AUTO`) para los ventiladores.

> El **toggle** muestra lo último que pidió el usuario. El estado real lo muestran los **indicators** de `estado-*`.

### 7.3 Límite de 30 datos/min

* El firmware cuenta sus publicaciones en una **ventana deslizante de 60 s**.
* Cada 6 s se publica **un** feed de datos, en rotación (temperatura → humedad → luz → suelo-promedio). Cada feed se actualiza cada ~24 s. Si un feed no tiene dato válido (p. ej. humedad con BMP280), se salta a otro en el mismo turno.
* En uso normal publica unos 12 datos/min (10 de datos y ~1.5 de estados periódicos), dejando margen para los clics del dashboard. Para cambiar el ritmo, edita `AIO_DATA_PERIOD_MS` en `config.h`; con la cuenta gratuita no bajes de 4000.
* Los **estados** tienen prioridad y se publican mientras la ventana tenga menos de 20.
* Los **datos** se publican solo si la ventana tiene menos de 15. Si no, el feed que tocaba se **pospone** (se reintenta el mismo) y el log lo avisa.
* Los mensajes de `…/throttle` y `…/errors` de Adafruit IO también se muestran en el log.

### 7.4 Métrica de mensajes MQTT

Todas las publicaciones usan QoS 1. Cada 60 s el log muestra:

```
I (…) wifi_mqtt: MQTT estadísticas: publicados=240 confirmados=239 (99.6 %) fallidos=0 recibidos=12 | ventana 16/30 por min
```

* `publicados`: el cliente aceptó el mensaje.
* `confirmados`: llegó el PUBACK del broker.
* El porcentaje es la métrica de ≥ 80 % de mensajes recibidos.

---

## 8. Valores configurables solo en `config.h`

Cambiarlos requiere recompilar:

* pines;
* `RGB_COMMON_ANODE`;
* `SOIL_SENSOR_ENABLED_MASK`;
* `BLE_PASSKEY`;
* `AIO_USE_TLS`;
* las claves de los feeds;
* los límites de velocidad de AIO;
* `PUMP_HARD_LIMIT_MS`;
* la detección de sensor desconectado (`SOIL_STUCK_*`).

---

## 9. Solución de problemas

| Síntoma | Causa probable |
|---|---|
| `Chip ID 0x58: es un BMP280` | Tu módulo es BMP280: mide temperatura y presión, pero la humedad sale `null`. El extractor solo responde a la temperatura. |
| `MQTT rechazado (código 5)` | Usuario o AIO key incorrectos. |
| `Error de transporte MQTT` | Revisa la conexión a Internet y la hora (para TLS). |
| La notificación `datos` llega cortada | La app no pidió MTU 512. |
| El teléfono no pide passkey | Borra el vínculo en el teléfono. El ESP32 borra el suyo solo (repeat pairing). |
| LED rojo parpadeando sin calor | Hay un sensor de suelo desconectado o no instalado. Ajusta `SOIL_SENSOR_ENABLED_MASK`. |
| No entra el modo cultivo | No hay hora: el ESP32 necesita Wi-Fi al menos una vez para SNTP. |
