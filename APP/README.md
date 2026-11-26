# Seed2Grow: app Android

App en **Kotlin + Jetpack Compose (Material 3)** que se conecta por **Bluetooth Low Energy** al ESP32 del invernadero (firmware en `../ESP32`). Muestra las lecturas en tiempo real, controla la bomba y los ventiladores, y cambia la configuración.

* Arquitectura MVVM: ViewModel + StateFlow + corrutinas.
* Navigation Compose, kotlinx.serialization y la API BLE nativa de Android (sin librerías de terceros para BLE).
* minSdk 26 (Android 8.0) y targetSdk 35.
* Interfaz en español basada en el diseño de Figma **"Seed2Grow · Rediseño"**: tipografía Manrope, paleta verde con un color por medición y tema **claro, oscuro o del sistema** (se elige en *Ajustes → Apariencia*).
* Versión **1.3.0** (versionCode 4). Pensada para el firmware 1.2.0.

---

## 1. Abrir el proyecto en Android Studio

1. Instala **Android Studio** (Ladybug 2024.2 o más nuevo). Ya trae el JDK 17 que se necesita.
2. *File → Open…* y elige esta carpeta (`APP`).
3. Android Studio lee `gradle/wrapper/gradle-wrapper.properties`, descarga Gradle 8.11.1 y sincroniza el proyecto. Si te pide instalar el **SDK 35**, acepta.
4. Conecta un teléfono con la **depuración USB** activada y presiona ▶ *Run*.

> El emulador de Android **no tiene Bluetooth real**. Para probar la app necesitas un teléfono físico.

> En la carpeta no vienen `gradlew` ni `gradle-wrapper.jar`. Android Studio no los necesita. Si quieres compilar desde la terminal, genéralos una vez con `gradle wrapper --gradle-version 8.11.1` (con un Gradle y un JDK 17 instalados) y después usa `./gradlew assembleDebug`.

### Estructura

```
app/src/main/java/mx/uabc/seed2grow/
├── Seed2GrowApp.kt          crea el BleManager y el repositorio (uno por app)
├── MainActivity.kt          Compose; cierra el GATT al salir
├── ble/
│   ├── BleConstants.kt      ← TODOS los UUID, el nombre y el MTU
│   ├── BleManager.kt        conexión, reconexión, emparejamiento, fuente de verdad (StateFlow)
│   ├── GattOperationQueue.kt cola de operaciones GATT (una a la vez, con timeout)
│   ├── BleScanner.kt        escaneo filtrado por nombre o UUID del servicio
│   └── PermisosBle.kt       permisos según la versión de Android
├── data/
│   ├── model/Modelos.kt     data classes del JSON (datos, estado, config, órdenes)
│   ├── Seed2GrowJson.kt     configuración de kotlinx.serialization
│   ├── CampoConfig.kt       campos editables + validación (mismos rangos que el firmware)
│   ├── DeviceStore.kt       recuerda el último invernadero
│   ├── TemaStore.kt         recuerda el tema elegido (claro / oscuro / sistema)
│   ├── WifiQr.kt            lee las credenciales Wi-Fi de un código QR (ML Kit)
│   └── Seed2GrowRepository.kt historial de 10 min + puerta hacia el BleManager
├── viewmodel/               Main, Conexion, Panel, Control, Config + fábrica
└── ui/
    ├── Seed2GrowRoot.kt     permisos → Scaffold con barra inferior y Snackbar
    ├── screens/             Permisos, Conexión, Panel, Control, Configuración, Acerca de
    ├── components/          indicador de conexión, tarjetas, ventilador animado, gráfica Canvas
    └── theme/               tokens del diseño de Figma: colores claro/oscuro y estilos de texto (S2G.colores, S2G.textos)
```

---

## 2. Dónde reemplazar los UUID

Todos están en **`app/src/main/java/mx/uabc/seed2grow/ble/BleConstants.kt`**.

Ya coinciden con el firmware de `../ESP32/main/ble.c`:

| Característica | UUID | Propiedades |
|---|---|---|
| servicio | `7a1c0001-5e2d-4b6a-9f3e-53656564324f` | |
| datos | `7a1c0002-…` | read, notify |
| control | `7a1c0003-…` | write 🔒 |
| wifi | `7a1c0004-…` | write 🔒 |
| adafruit | `7a1c0005-…` | write 🔒 |
| config | `7a1c0006-…` | read, write 🔒 |
| comando | `7a1c0007-…` | write 🔒 |
| estado | `7a1c0008-…` | read, notify |

Si cambias los UUID en el firmware, cámbialos también en `BleConstants.kt`. 🔒 = requiere emparejamiento con PIN.

---

## 3. Pantallas

| Pantalla | Qué muestra o hace |
|---|---|
| **Permisos** | Pide los permisos de Bluetooth y explica para qué son (ver sección 6) |
| **Conexión** | Invernadero actual con su señal; buscar invernaderos cercanos; conectar, desconectar u olvidar |
| **Panel** | Estado general ("Todo en orden" o el problema), temperatura, humedad, presión, luz, humedad del suelo por sensor, gráfica de los últimos 10 min y conectividad |
| **Control** | Inyector y extractor (Auto / Encendido / Apagado), bomba con "Regar N segundos" y "Todo a automático" |
| **Ajustes** | Tema; Wi-Fi y Adafruit IO; todos los umbrales y tiempos; calibración de los sensores de suelo; reinicio del ESP32 |
| **Acerca de** | Versión de la app y del firmware, datos del proyecto e integrantes |

La barra superior muestra el nombre de la sección y el indicador de conexión (al tocarlo se abre Conexión). La barra inferior tiene Panel, Control, Ajustes y Acerca de.

### Diseño (Figma)

* Los colores y estilos de texto de `ui/theme/Theme.kt` llevan los mismos nombres que las variables del archivo de Figma (`color/bg`, `color/primary`, `Headline`, `Caption`…). Si cambian en Figma, se cambian ahí.
* Fuentes en `res/font`: Manrope (Medium, SemiBold, Bold y ExtraBold) y JetBrains Mono para las direcciones MAC.
* Cada medición tiene su color: temperatura naranja, humedad azul, presión morado, luz amarillo y suelo café.

### Wi-Fi por código QR

En *Ajustes → Conexión a internet → Modificar conexión → Red Wi-Fi* el botón **"Escanear código QR del Wi-Fi"** llena el SSID y la contraseña. Usa el escáner de Google (`play-services-code-scanner`), que abre su propia cámara, así que la app **no pide permiso de cámara**. Sirve el QR que muestra otro teléfono en *Ajustes → Wi-Fi → Compartir* o la etiqueta QR de algunos módems.

---

## 4. Cómo funciona la conexión

1. **Escaneo:** filtra por el nombre `Seed2Grow` **o** por el UUID del servicio. Muestra la intensidad de la señal (RSSI) de cada dispositivo.
2. **Conexión:** pide un **MTU de 517**. Después descubre los servicios, activa las notificaciones de `datos` y `estado` (escribe el CCCD `0x2902`), lee `datos` y `estado`, y al final lee `config`.
   * Se pide 517 y no 247 porque los JSON de `datos` y `config` miden ~350–450 bytes y el ESP32 recorta cada notificación a MTU − 3. El ESP32 acepta hasta 512.
3. **Emparejamiento:** `config` (y las escrituras protegidas) disparan el diálogo de Android para escribir el **PIN de 6 dígitos**. Por defecto es `123456` (`BLE_PASSKEY` en `ESP32/main/config.h`). La app espera a que termine el vínculo y reintenta la operación. Si el usuario cancela o escribe mal el PIN, aparece un aviso.
4. **Cola GATT:** Android no permite dos operaciones GATT a la vez. `GattOperationQueue` ejecuta una sola, espera su callback y tiene timeout de 6 s.
5. **Reconexión automática:** si se pierde la conexión, la app busca el invernadero de nuevo y reconecta, esperando 2, 4, 8… hasta 30 s entre intentos. Arriba a la derecha siempre se ve el estado: *Desconectado / Buscando… / Conectando… / Conectado*.
6. **Último dispositivo:** se guarda, y al abrir la app se conecta solo.
7. **Al salir** (botón atrás) se llama a `BluetoothGatt.close()` para no dejar conexiones colgadas.

### Confirmación de las órdenes

Después de una orden, la pantalla de Control **no** muestra el valor que se mandó. Muestra el estado **real** que llega en la notificación `datos`. Mientras tanto, ese control muestra un indicador de carga.

Si el ESP32 rechaza la orden, por ejemplo `"segundos debe estar entre 1 y 10"`, el motivo llega en `estado.error` y se muestra en un Snackbar.

### Diferencias con el documento de diseño

* Los modelos usan los nombres **reales** del firmware: `min_riego`, `cultivo` y `suelo` con `null` para un sensor desconectado.
* Gracias a `@JsonNames`, también aceptan los nombres del documento de diseño: `min_ultimo_riego`, `modo_cultivo`, `suelo_ok`, `wifi` y `mqtt`.
* Todos los campos tienen valor por defecto, así que si el firmware agrega campos la app no truena.
* El estado de Wi-Fi y de MQTT se toma de la característica `estado`. El firmware no lo manda en `datos`.
* El slider de riego va de 1 a `riego_manual_max_s`, que se lee de `config`. Por defecto es 10 s.

---

## 5. Probar la app sin el ESP32 (nRF Connect)

Con la app **nRF Connect for Mobile** (Nordic) en un **segundo teléfono** puedes simular el servidor GATT:

1. En nRF Connect abre el menú ☰ y entra a **Configure GATT server**.
2. Crea un servicio con UUID `7a1c0001-5e2d-4b6a-9f3e-53656564324f` y agrégale las 7 características con sus UUID y propiedades (tabla de la sección 2):
   * `datos` y `estado`: *Read* y *Notify*. nRF Connect agrega solo el descriptor CCCD `0x2902`.
   * `control`, `wifi`, `adafruit` y `comando`: *Write*.
   * `config`: *Read* y *Write*.
3. Pon como valor inicial (texto UTF-8) un JSON de ejemplo:
   * `datos`:
     ```json
     {"temp":26.4,"hum":58.2,"pres":1012.6,"luz":73,"suelo":[45,50,38,61,null],"suelo_prom":49,"bomba":{"on":false,"modo":"AUTO"},"inyector":{"on":true,"modo":"AUTO"},"extractor":{"on":true,"modo":"MANUAL"},"min_riego":12,"riegos":3,"regando_ms":0,"proteccion":false,"renovacion":false,"cultivo":true,"error_sensor":false}
     ```
   * `estado`:
     ```json
     {"wifi":"conectado","ssid":"MiRed","ip":"192.168.1.50","rssi":-61,"mqtt":"conectado","mqtt_pub":120,"mqtt_ack":119,"fw":"1.2.0","uptime_s":3600}
     ```
   * `config`: el JSON de la sección 6.5 de `../ESP32/README.md`.
4. En la pestaña **Advertiser**, crea un anuncio con el nombre `Seed2Grow` (o con el UUID del servicio) y actívalo.
5. En Seed2Grow toca **Buscar** y conéctate al teléfono simulador.
6. Para probar las notificaciones, cambia el valor de `datos` en nRF Connect y envía *Notify*.

Notas:
* nRF Connect no pide PIN como el ESP32. El emparejamiento puede ser "Just Works" o no ocurrir, según el teléfono.
* Las escrituras se ven en el log de nRF Connect. Ahí puedes revisar el JSON exacto que manda la app.
* Como nRF Connect no responde con `estado.error`, la pantalla de Control libera el indicador de carga cuando llega el siguiente `datos` o a los 7 s.

---

## 6. Permisos

| Android | Permiso | Para qué |
|---|---|---|
| 12 o superior (API 31+) | `BLUETOOTH_SCAN` (con `neverForLocation`) | buscar el invernadero, sin usar la ubicación |
| 12 o superior (API 31+) | `BLUETOOTH_CONNECT` | conectar, leer, escribir y emparejar |
| 11 o inferior (API ≤ 30) | `BLUETOOTH`, `BLUETOOTH_ADMIN` | Bluetooth clásico (se conceden al instalar) |
| 11 o inferior (API ≤ 30) | `ACCESS_FINE_LOCATION` | Android lo exige para escanear BLE; la app no usa la ubicación |

* Los permisos de tiempo de ejecución se piden en una pantalla que explica para qué sirven.
* Si los niegas, la app ofrece abrir los ajustes.
* Si el Bluetooth está apagado, la app pide activarlo.
* En Android 11 o inferior también tiene que estar encendida la **ubicación** del teléfono para encontrar dispositivos.

---

## 7. Pendiente antes de entregar

* Cambia el PIN del ESP32 (`BLE_PASSKEY` en el firmware). El texto de ayuda de la app está en `BleConstants.PASSKEY_POR_DEFECTO`.
