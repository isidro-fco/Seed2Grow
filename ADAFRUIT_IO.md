# Seed2Grow: configuración de Adafruit IO (10 feeds)

Guía paso a paso para dejar Adafruit IO listo para el firmware Seed2Grow **v1.1.0**
del ESP32: cuenta, feeds, dashboard y comprobación.

> El firmware usa **exactamente 10 feeds**, el máximo de la cuenta gratuita.
> No se pueden agregar más desde la configuración; el código no compila si el
> número cambia. Lo demás (presión, cada sensor de suelo, modo AUTO/MANUAL y
> "Todo a automático") **solo se ve y se controla desde la app por BLE**.

---

## Índice

1. [Qué va a Adafruit IO y qué no](#1-qué-va-a-adafruit-io-y-qué-no)
2. [Crear la cuenta y obtener la AIO Key](#2-crear-la-cuenta-y-obtener-la-aio-key)
3. [Crear los 10 feeds](#3-crear-los-10-feeds)
4. [Credenciales en el ESP32](#4-credenciales-en-el-esp32)
5. [Crear el dashboard](#5-crear-el-dashboard)
6. [Acomodar el dashboard](#6-acomodar-el-dashboard)
7. [Comprobar que todo funciona](#7-comprobar-que-todo-funciona)
8. [Límites de la cuenta gratuita](#8-límites-de-la-cuenta-gratuita)
9. [Solución de problemas](#9-solución-de-problemas)

---

## 1. Qué va a Adafruit IO y qué no

### Los 10 feeds

| # | Feed (key exacta) | Dirección | Valores | Frecuencia |
|---|---|---|---|---|
| 1 | `temperatura` | ESP32 → Adafruit | °C con 1 decimal (ej. `24.6`) | cada ~24 s |
| 2 | `humedad` | ESP32 → Adafruit | % HR con 1 decimal | cada ~24 s |
| 3 | `luz` | ESP32 → Adafruit | 0–100 (%) | cada ~24 s |
| 4 | `suelo-promedio` | ESP32 → Adafruit | 0–100 (%) promedio de los sensores válidos | cada ~24 s |
| 5 | `estado-bomba` | ESP32 → Adafruit | `ON` / `OFF` | al cambiar + cada 120 s |
| 6 | `estado-inyector` | ESP32 → Adafruit | `ON` / `OFF` | al cambiar + cada 120 s |
| 7 | `estado-extractor` | ESP32 → Adafruit | `ON` / `OFF` | al cambiar + cada 120 s |
| 8 | `control-bomba` | Adafruit → ESP32 | segundos de riego (`1` … máximo, por defecto `10`); `0` se ignora | cuando presionas |
| 9 | `control-inyector` | Adafruit → ESP32 | `ON`, `OFF` o `AUTO` | cuando presionas |
| 10 | `control-extractor` | Adafruit → ESP32 | `ON`, `OFF` o `AUTO` | cuando presionas |

Detalles:
- El ESP32 publica **un feed de datos cada 6 s** en rotación
  (temperatura → humedad → luz → suelo-promedio), así que cada uno se actualiza cada ~24 s.
- Si un sensor no responde, su feed **no se publica** (no manda ceros falsos).
  Si el sensor es un BMP280, que no mide humedad, `humedad` nunca se publica.
- Los valores de control no distinguen mayúsculas (`on`, `On` y `ON` valen lo mismo).
- El ESP32 **no** lee el último valor guardado de los feeds de control al reconectarse,
  para no repetir riegos viejos. El estado real siempre está en los feeds `estado-*`.

### Solo por la app (BLE)

| Dato / acción | Dónde |
|---|---|
| Presión atmosférica | App → Panel (tarjeta "Presión") |
| Humedad de cada sensor de suelo (1 a 5) | App → Panel ("Humedad del suelo") |
| Modo AUTO / MANUAL de cada actuador | App → Control |
| "Todo a automático" (bomba + ventiladores) | App → Control (botón inferior) |
| Poner la bomba en AUTO | App → Control |
| Wi-Fi, umbrales, calibración, reinicio | App → Configuración |

---

## 2. Crear la cuenta y obtener la AIO Key

1. Entra a <https://io.adafruit.com> y pulsa **Get Started for Free**. Si ya tienes cuenta
   de Adafruit, solo inicia sesión.
2. Arriba a la derecha pulsa el **icono de llave amarilla** ("My Key" / "API Key").
3. Anota:
   - **Username**: tu usuario, por ejemplo `isidro_fco`. Distingue mayúsculas.
   - **Active Key**: empieza con `aio_`.
4. **No compartas la Active Key.** Si se filtra, pulsa **Regenerate Key** en esa misma
   ventana. La anterior deja de funcionar, y tendrás que actualizarla en `secrets.h`
   o desde la app.

---

## 3. Crear los 10 feeds

### 3.1 Crear el grupo `Seed2Grow` (obligatorio)

El firmware espera los feeds **dentro del grupo `Seed2Grow`**. Adafruit les pone a esos feeds
la key con el prefijo del grupo: `seed2grow.temperatura`, `seed2grow.suelo-promedio`, etc.
Ese prefijo está definido en el firmware (`AIO_GROUP_PREFIX` en `ESP32/main/config.h`).

1. Menú superior → **Feeds** → **New Group**.
2. Name: `Seed2Grow` · Description: `Mini invernadero`. Pulsa **Create**.
   La key del grupo debe quedar `seed2grow`.

> Si creas los feeds **fuera** de un grupo (key sin prefijo, p. ej. `temperatura`), cambia
> `AIO_GROUP_PREFIX` a `""` en `config.h`, recompila y flashea. Si el prefijo no coincide,
> Adafruit intenta crear feeds nuevos y responde **"Feed limit reached"**.

### 3.2 Crear cada feed

Repite esto **10 veces**, una por cada fila de la tabla:

1. Abre el grupo **Seed2Grow** y pulsa **+ New Feed** (así el feed queda dentro del grupo).
2. **Name**: escribe exactamente el nombre de la tabla, en minúsculas, sin acentos ni espacios.
   Adafruit genera la key `seed2grow.<nombre>`.
3. **Description**: opcional; usa la de la tabla.
4. Pulsa **Create**.

| Name / Key | Description sugerida |
|---|---|
| `temperatura` | Temperatura del aire (°C) |
| `humedad` | Humedad relativa del aire (%) |
| `luz` | Nivel de luz (%) |
| `suelo-promedio` | Humedad promedio del suelo (%) |
| `estado-bomba` | Estado real de la bomba (ON/OFF) |
| `estado-inyector` | Estado real del ventilador inyector (ON/OFF) |
| `estado-extractor` | Estado real del ventilador extractor (ON/OFF) |
| `control-bomba` | Orden de riego: segundos |
| `control-inyector` | Orden inyector: ON / OFF / AUTO |
| `control-extractor` | Orden extractor: ON / OFF / AUTO |

### 3.3 Verificar las keys

Este es el error más común, así que vale la pena revisarlo:

1. Abre cada feed → panel derecho **Feed Info**.
2. Revisa que **Key** sea `seed2grow.` + el nombre de la tabla. Por ejemplo,
   `seed2grow.suelo-promedio` con guion, no `seed2grow.suelo_promedio`.
3. Si está mal, pulsa **Edit** (lápiz) y corrige la **Key**.

Al final, la lista de **Feeds** debe tener **10 feeds** y ninguno más. Si tenías feeds
viejos (`presion`, `suelo-detalle`, `modo`, `control-modo`), **bórralos**: cuentan contra
el límite de 10 aunque el ESP32 ya no los use.

### 3.4 (Opcional) Privacidad

Por defecto los feeds son **privados**. Déjalos así, sobre todo los `control-*`: un feed
de control público permitiría a cualquiera regar o encender los ventiladores.

---

## 4. Credenciales en el ESP32

El ESP32 busca las credenciales en este orden:

1. **Las guardadas desde la app** (Configuración → Adafruit IO), en la memoria NVS.
2. Si no hay, **las grabadas en el firmware**, en `ESP32/main/secrets.h`:

   ```c
   #define AIO_DEFAULT_USER   "tu_usuario"
   #define AIO_DEFAULT_KEY    "aio_xxxxxxxxxxxxxxxxxxxxxxxxxxxx"
   ```

   Después de cambiarlas, recompila y flashea:

   ```bash
   cd ESP32
   . ~/esp/esp-idf/export.sh
   idf.py -p /dev/ttyUSB0 flash
   ```

   `secrets.h` está en `.gitignore`: no se sube a ningún repositorio. En el repositorio va
   la plantilla `secrets.example.h` (sin datos reales). Para crear el tuyo:

   ```bash
   cp ESP32/main/secrets.example.h ESP32/main/secrets.h
   ```

   Si no existe `secrets.h`, el firmware compila con la plantilla (credenciales vacías) y
   las credenciales se configuran desde la app.

> **El Wi-Fi sigue siendo obligatorio desde la app.** Sin Wi-Fi no hay MQTT. En la app ve
> a **Configuración → Wi-Fi**, escribe SSID y contraseña y guarda. El emparejamiento BLE
> pide el passkey `123456` (definido en `ESP32/main/config.h`, `BLE_PASSKEY`).

En la app, **Panel → Estado del invernadero → Adafruit IO** muestra
`Conectado como <usuario>` cuando todo está bien.

---

## 5. Crear el dashboard

1. Menú superior → **Dashboards** → **New Dashboard**.
2. Name: `Seed2Grow` · Description: `Mini invernadero inteligente`. Pulsa **Create**.
3. Abre el dashboard. Arriba a la derecha está el **engrane (Dashboard Settings)**; usa
   **Create New Block** para cada bloque.

Por cada bloque: **Create New Block** → elige el tipo → **elige el feed** → **Next step** →
llena las opciones → **Create block**.

Abajo están los **13 bloques recomendados**. Varios bloques pueden usar el mismo feed y no
cuentan como feeds extra.

---

### 5.1 Lecturas: bloques **Gauge** (4)

| Bloque | Feed | Block Title | Gauge Min | Gauge Max | Low Warning | High Warning | Decimal Places | Gauge Label |
|---|---|---|---|---|---|---|---|---|
| A | `temperatura` | Temperatura | `0` | `50` | `18` | `30` | `1` | `°C` |
| B | `humedad` | Humedad aire | `0` | `100` | `60` | `85` | `1` | `%` |
| C | `suelo-promedio` | Humedad suelo | `0` | `100` | `45` | `85` | `0` | `%` |
| D | `luz` | Luz | `0` | `100` | — | — | `0` | `%` |

Por qué esos avisos (valores por defecto del firmware, ajustados para **germinar lentejas**;
cámbialos si los ajustas en la app):
- `18 °C` = por debajo, la lenteja germina mucho más lento (óptimo ~23–27 °C).
- `30 °C` = temperatura de alarma (`alarma_t`): fuera del rango óptimo.
- `85 %` HR = el extractor se enciende (`ext_on_h`) para evitar hongos.
- `45 %` suelo = umbral de riego automático (`umbral_suelo`).
- `85 %` suelo = sustrato demasiado mojado: la lenteja se pudre con el encharcamiento.

---

### 5.2 Historial: bloques **Line Chart** (2)

**Bloque E · "Clima (24 h)"**
- Feeds: marca **`temperatura`** y **`humedad`**. Un Line Chart acepta varios feeds.
- Show History: `24 hours`
- X-Axis Label: `Hora` · Y-Axis Label: `°C / %`
- Y-Axis Minimum: `0` · Y-Axis Maximum: `100`
- Decimal Places: `1` · Grid Lines: **Yes** · Step Plot: **No**

**Bloque F · "Suelo y luz (24 h)"**
- Feeds: **`suelo-promedio`** y **`luz`**
- Show History: `24 hours`
- Y-Axis Minimum: `0` · Y-Axis Maximum: `100`
- Decimal Places: `0` · Grid Lines: **Yes** · Step Plot: **No**

---

### 5.3 Estado real: bloques **Indicator** (3)

Muestran el estado **real** que reporta el ESP32. Fíate de estos, no de la posición de
los botones.

| Bloque | Feed | Block Title | Conditions | On Color | Off Color |
|---|---|---|---|---|---|
| G | `estado-bomba` | Bomba | `=` `ON` | azul | gris |
| H | `estado-inyector` | Inyector | `=` `ON` | verde | gris |
| I | `estado-extractor` | Extractor | `=` `ON` | verde | gris |

En la pantalla de opciones del Indicator, en **Conditions**, elige el operador **"="**
(equal to) y escribe `ON` como valor.

---

### 5.4 Riego: bloques **Momentary Button** (2)

Mantener presionado no hace nada especial: al **presionar** se manda el número de segundos
y al **soltar** se manda `0`, que el ESP32 ignora.

**Bloque J · "Regar 5 s"**
- Feed: `control-bomba`
- Button Text: `Regar 5 s`
- Press Value: `5`
- Release Value: `0`

**Bloque K · "Regar 10 s"**
- Feed: `control-bomba`
- Button Text: `Regar 10 s`
- Press Value: `10`
- Release Value: `0`

> El máximo de segundos lo pone `riego_manual_max_s` (por defecto `10`, se cambia en la
> app → Configuración). Si mandas un valor mayor, el ESP32 rechaza la orden.
> Durante los primeros 5 s tras cada reconexión MQTT, el ESP32 ignora `control-bomba`
> para no repetir un riego viejo.

---

### 5.5 Ventiladores: **Toggle** + **Momentary Button** (2 + 2)

Un Toggle solo maneja dos valores (ON/OFF), y para volver a automático hace falta
mandar `AUTO`. Por eso cada ventilador lleva **dos bloques**.

**Bloque L · "Inyector ON/OFF"** (Toggle)
- Feed: `control-inyector`
- Button On Text: `Encender` · Button On Value: `ON`
- Button Off Text: `Apagar` · Button Off Value: `OFF`

**Bloque M · "Inyector AUTO"** (Momentary Button)
- Feed: `control-inyector`
- Button Text: `Inyector AUTO`
- Press Value: `AUTO`
- Release Value: `AUTO`. Mandar `AUTO` dos veces no tiene efecto extra.

**Bloque N · "Extractor ON/OFF"** (Toggle)
- Feed: `control-extractor`
- On: `Encender` / `ON` · Off: `Apagar` / `OFF`

**Bloque O · "Extractor AUTO"** (Momentary Button)
- Feed: `control-extractor`
- Button Text: `Extractor AUTO`
- Press Value: `AUTO` · Release Value: `AUTO`

> Al encender o apagar un ventilador desde Adafruit, el ventilador pasa a **MANUAL**.
> Vuelve a AUTO solo cuando pulsas el botón AUTO o cuando pasa el tiempo de regreso
> automático (`manual_min`, por defecto 30 min). Si la **protección por temperatura** se
> activa (≥ 34 °C por defecto), los ventiladores se encienden aunque estén en manual.
>
> El Toggle recuerda la última posición que **tú** le diste, no la real. Si el ventilador
> regresó solo a AUTO, el Toggle puede quedarse en "Encender". El estado verdadero está en
> los Indicators G, H e I.

(Opcional) **Bloque P · "Notas"**: un bloque **Text** sin feed, o un **Divider**, para
separar las zonas.

---

## 6. Acomodar el dashboard

1. Pulsa el engrane → **Edit Layout**.
2. Arrastra los bloques desde la esquina para cambiarles el tamaño y muévelos así:

```
┌───────────────┬───────────────┬───────────────┬───────────────┐
│ A Temperatura │ B Humedad     │ C Suelo       │ D Luz         │   ← Gauges
├───────────────┴───────────────┼───────────────┴───────────────┤
│ E Clima (24 h)                │ F Suelo y luz (24 h)          │   ← Line charts
├───────────────┬───────────────┼───────────────┬───────────────┤
│ G Bomba ●     │ J Regar 5 s   │ K Regar 10 s  │               │   ← Bomba
├───────────────┼───────────────┼───────────────┤               │
│ H Inyector ●  │ L ON/OFF      │ M AUTO        │               │   ← Inyector
├───────────────┼───────────────┼───────────────┤               │
│ I Extractor ● │ N ON/OFF      │ O AUTO        │               │   ← Extractor
└───────────────┴───────────────┴───────────────┴───────────────┘
```

3. Pulsa **Save Layout**.
4. (Opcional) Engrane → **Dashboard Privacy**: déjalo **Private**. Si lo haces público,
   cualquiera con el enlace podría usar los botones.
5. En el celular, Adafruit IO se ve bien en el navegador. Desde ahí puedes "Agregar a
   pantalla de inicio" para tenerlo como app.

---

## 7. Comprobar que todo funciona

### 7.1 En el monitor serie del ESP32

```bash
cd ESP32
. ~/esp/esp-idf/export.sh
idf.py -p /dev/ttyUSB0 monitor      # salir: Ctrl + ]
```

Debes ver, en orden:

```
wifi_mqtt: Conectando a Adafruit IO como "tu_usuario" (TLS 8883)
wifi_mqtt: MQTT conectado a Adafruit IO
wifi_mqtt: MQTT estadísticas: publicados=… confirmados=… | ventana 23/30 por min
```

Y al presionar un botón del dashboard:

```
wifi_mqtt: Orden de Adafruit IO aceptada: control-bomba = 5
```

### 7.2 En Adafruit IO

1. **Feeds** → abre `temperatura`: debe llegar un dato nuevo cada ~24 s.
2. Abre `estado-bomba`: al menos un dato por minuto.
3. Pulsa **Regar 5 s**: el Indicator **Bomba** se pone en `ON` unos segundos y vuelve a `OFF`.
4. Pulsa **Inyector → Encender**: el Indicator **Inyector** pasa a `ON`. Pulsa
   **Inyector AUTO** para devolverlo al control automático.

### 7.3 En la app

**Panel → Estado del invernadero → Adafruit IO** debe decir
`Conectado como tu_usuario (N/N mensajes confirmados)`.

---

## 8. Límites de la cuenta gratuita

| Límite | Valor | Cómo lo respeta el firmware |
|---|---|---|
| Feeds | 10 | Usa exactamente 10; el código no compila con otra cantidad |
| Datos por minuto | 30 | Publica ~23/min (20 de datos + 3 de estado) y tiene un tope propio de 28 |
| Dashboards | 5 | Solo se necesita 1 |
| Historial | 30 días | — |

Lo que mandas desde el dashboard (botones) también cuenta contra los 30 datos por minuto.
No presiones botones sin parar.

Si te pasas, Adafruit manda un aviso al tema `tu_usuario/throttle` y bloquea
temporalmente. El ESP32 lo muestra en el monitor serie como:

```
wifi_mqtt: Adafruit IO avisa límite de velocidad: …
```

---

## 9. Solución de problemas

| Síntoma | Causa probable | Solución |
|---|---|---|
| `MQTT rechazado (código 5): revisa usuario y AIO key` | Usuario o key incorrectos, o key regenerada | Corrige `secrets.h` y flashea, o guárdalas desde la app |
| App: "Adafruit IO: Sin configurar" | No hay credenciales ni en la app ni en `secrets.h` | Llena `secrets.h` o configúralas en la app |
| App: "Wi-Fi: Sin configurar" | Falta el Wi-Fi | App → Configuración → Wi-Fi |
| `Feed limit reached` en Adafruit | La key no coincide (falta o sobra el prefijo `seed2grow.`) y Adafruit intenta crear otro feed | Revisa las keys (sección 3.3) y `AIO_GROUP_PREFIX` |
| Un feed no recibe datos | Key mal escrita en Adafruit, o sensor desconectado | Revisa la key en **Feed Info** (sección 3.3); revisa el sensor en la app |
| `humedad` nunca recibe datos | El sensor es BMP280 (no mide humedad) | Normal; usa un BME280 si la necesitas |
| Error "feed limit reached" al crear un feed | Ya hay 10 feeds (o feeds viejos) | Borra los que no estén en la tabla |
| El botón de riego no hace nada | Valor mayor que `riego_manual_max_s`, o presionado justo tras reconectar | Usa ≤ 10 s; espera 5 s después de reconectar |
| El Toggle no coincide con el ventilador | El ventilador regresó solo a AUTO | Normal; fíate de los Indicators `estado-*` |
| `Adafruit IO reporta error: …` en el monitor | Adafruit rechazó un dato (p. ej. feed inexistente) | El mensaje dice qué feed; créalo con la key correcta |
| Datos llegan pero se cortan a ratos | Límite de 30/min por botones del dashboard | Espera un minuto; evita pulsar en ráfaga |
