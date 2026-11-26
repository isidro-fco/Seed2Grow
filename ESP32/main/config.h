/*
 * config.h - Configuración central de Seed2Grow.
 *
 * Aquí están TODOS los pines, constantes y valores por defecto.
 * Los valores marcados como "DEF_" son los que se usan la primera vez
 * (o tras borrar la NVS); después se pueden cambiar por BLE y quedan
 * guardados en NVS.
 */
#pragma once

#include "driver/gpio.h"
#include "hal/adc_types.h"

/* ------------------------------------------------------------------ */
/* Identificación                                                     */
/* ------------------------------------------------------------------ */
#define FW_VERSION              "1.2.0"
#define DEVICE_NAME             "Seed2Grow"
#define WIFI_HOSTNAME           "seed2grow"

/* ------------------------------------------------------------------ */
/* Relés (módulo de 4 relés, activo en NIVEL BAJO)                    */
/* ------------------------------------------------------------------ */
#define PIN_RELAY_PUMP          GPIO_NUM_13   /* IN3 -> bomba 12 V            */
#define PIN_RELAY_INJECTOR      GPIO_NUM_18   /* IN1 -> ventilador 1 inyector */
#define PIN_RELAY_EXTRACTOR     GPIO_NUM_19   /* IN2 -> ventilador 2 extractor*/
#define RELAY_ACTIVE_LEVEL      0             /* 0 = encendido, 1 = apagado   */

/* ------------------------------------------------------------------ */
/* Bus I2C (BME280 + OLED SSD1306)                                    */
/* ------------------------------------------------------------------ */
#define PIN_I2C_SDA             GPIO_NUM_21
#define PIN_I2C_SCL             GPIO_NUM_22
#define I2C_FREQ_HZ             400000
#define I2C_TIMEOUT_MS          50
#define BME280_I2C_ADDR         0x76
#define SSD1306_I2C_ADDR        0x3C

/* ------------------------------------------------------------------ */
/* LED RGB por PWM (LEDC)                                             */
/* ------------------------------------------------------------------ */
#define PIN_RGB_R               GPIO_NUM_25
#define PIN_RGB_G               GPIO_NUM_26
#define PIN_RGB_B               GPIO_NUM_27
#define RGB_COMMON_ANODE        0             /* 0 = cátodo común, 1 = ánodo común */
#define RGB_PWM_FREQ_HZ         5000
#define RGB_BLINK_PERIOD_MS     500           /* medio periodo del parpadeo */

/* ------------------------------------------------------------------ */
/* ADC1 (solo ADC1: ADC2 no funciona con Wi-Fi activo)                */
/* ------------------------------------------------------------------ */
#define SOIL_SENSOR_COUNT       5
/* FC-28 #1..#5: GPIO36(CH0), GPIO39(CH3), GPIO32(CH4), GPIO33(CH5), GPIO35(CH7) */
#define SOIL_ADC_CHANNELS       { ADC_CHANNEL_0, ADC_CHANNEL_3, ADC_CHANNEL_4, ADC_CHANNEL_5, ADC_CHANNEL_7 }
/* Fotorresistencia: GPIO34 (CH6) */
#define LIGHT_ADC_CHANNEL       ADC_CHANNEL_6
#define ADC_ATTENUATION         ADC_ATTEN_DB_12
#define ADC_SAMPLES             8             /* lecturas promediadas por sensor */
#define ADC_CAL_SAMPLES         32            /* lecturas para calibrar */
#define ADC_MAX_RAW             4095

/* Máscara de sensores de suelo instalados (bit0 = #1 ... bit4 = #5).
 * Si un sensor no está instalado, quita su bit para que no marque error. */
#define SOIL_SENSOR_ENABLED_MASK 0x1F

/* Calibración por defecto de los FC-28 (más voltaje = más seco) */
#define SOIL_DEFAULT_DRY        4095
#define SOIL_DEFAULT_WET        1500
#define SOIL_CAL_MIN_SPAN       100           /* seco - mojado mínimo aceptado */

/* Detección de sensor "desconectado": lectura pegada a 0 o a 4095 */
#define SOIL_STUCK_LOW_RAW      15
#define SOIL_STUCK_HIGH_RAW     4080
#define SOIL_STUCK_CYCLES       5             /* ciclos seguidos (5 x 2 s = 10 s) */

/* ------------------------------------------------------------------ */
/* Control automático (valores por defecto, modificables por BLE)     */
/* ------------------------------------------------------------------ */
#define CONTROL_CYCLE_MS        2000

/* Valores ajustados para GERMINAR LENTEJAS (Lens culinaris):
 *  - Temperatura óptima de germinación ~23-27 °C; por encima de ~30 °C se
 *    frena y cerca de 35 °C cae fuerte.
 *  - Muy sensibles al encharcamiento (las semillas se pudren / damping-off):
 *    sustrato siempre húmedo pero nunca saturado -> riegos cortos y espaciados.
 *  - Humedad ambiental alta ayuda a germinar, pero >85 % favorece hongos ->
 *    se ventila al pasar de 85 % y renovaciones de aire frecuentes. */
#define DEF_SOIL_THRESHOLD_PCT  45            /* regar si promedio < 45 % (húmedo, no saturado) */
#define DEF_PUMP_MAX_MS         2000          /* riego automático corto (2 s)     */
#define DEF_PUMP_MANUAL_MAX_S   10            /* N máximo para "regar N segundos" */
#define DEF_PUMP_MIN_INTERVAL_S 900           /* 15 min entre riegos: deja que el agua se reparta */
#define PUMP_HARD_LIMIT_MS      60000         /* límite absoluto de cualquier riego */
#define PUMP_WATCHDOG_MARGIN_MS 300           /* respaldo por hardware-timer       */
#define IRRIGATION_WARMUP_CYCLES 3            /* ciclos antes del primer riego auto */

#define DEF_EXT_ON_TEMP         27.0f         /* extractor ON  si T >= 27 °C (tope del óptimo) ... */
#define DEF_EXT_ON_HUM          85.0f         /* ... o HR >= 85 % (riesgo de hongos)          */
#define DEF_EXT_OFF_TEMP        25.5f         /* extractor OFF si T < 25.5 °C ...             */
#define DEF_EXT_OFF_HUM         78.0f         /* ... y HR < 78 %                              */
#define DEF_INJ_ON_TEMP         29.0f         /* inyector ON  si T >= 29 °C (segunda etapa)   */
#define DEF_INJ_OFF_TEMP        27.5f         /* inyector OFF si T < 27.5 °C                  */

#define DEF_SAFETY_TEMP         34.0f         /* protección: ventiladores forzados (antes del daño a ~35 °C) */
#define SAFETY_HYSTERESIS       1.0f          /* sale de protección a T < 33 °C    */
#define DEF_ALARM_TEMP          30.0f         /* LED rojo parpadeando: fuera del óptimo */

#define DEF_RENEW_ENABLED       1             /* renovación de aire activada       */
#define DEF_RENEW_INTERVAL_MIN  20            /* aire fresco frecuente contra hongos */
#define DEF_RENEW_DURATION_S    60

/* La lenteja germina sin luz; tras emerger necesita ~14 h de luz al día */
#define DEF_LIGHT_ON_MIN        (6 * 60)      /* 06:00 */
#define DEF_LIGHT_OFF_MIN       (20 * 60)     /* 20:00 (14 h) */

#define DEF_MANUAL_TIMEOUT_MIN  30            /* MANUAL -> AUTO tras 30 min */

/* ------------------------------------------------------------------ */
/* Hora                                                               */
/* ------------------------------------------------------------------ */
#define TIMEZONE                "PST8PDT,M3.2.0,M11.1.0"   /* Tijuana */
#define SNTP_SERVER             "pool.ntp.org"

/* ------------------------------------------------------------------ */
/* Wi-Fi                                                              */
/* ------------------------------------------------------------------ */
#define WIFI_RETRY_MIN_MS       2000
#define WIFI_RETRY_MAX_MS       120000

/* ------------------------------------------------------------------ */
/* Adafruit IO (MQTT)                                                 */
/* ------------------------------------------------------------------ */
#define AIO_USE_TLS             1             /* 1 = mqtts:8883, 0 = mqtt:1883 */
#define AIO_HOST                "io.adafruit.com"
/* Cada AIO_DATA_PERIOD_MS se publica UN feed de datos, en rotación
 * (temperatura -> humedad -> luz -> suelo-promedio).
 * 6 s = 10 datos/min; cada feed se actualiza cada ~24 s.
 * Ritmo conservador: los clics del dashboard y las reconexiones también
 * cuentan contra los 30 datos/min de la cuenta gratuita. */
#define AIO_DATA_PERIOD_MS      6000
#define AIO_STATE_PERIOD_S      120           /* feeds de estado (además de al cambiar) */
#define AIO_RATE_LIMIT_PER_MIN  30            /* límite cuenta gratuita   */
#define AIO_RATE_HARD_LIMIT     20            /* tope propio para estados (deja ~10 de margen) */
/* Datos solo por debajo de esto: 10 datos + ~1.5 estados periódicos = ~12/min,
 * así que 15 deja pasar la rotación normal y reserva espacio para cambios de estado */
#define AIO_RATE_DATA_LIMIT     15
#define AIO_IGNORE_PUMP_AFTER_CONNECT_MS 5000 /* ignora control-bomba tras reconectar */
#define AIO_STATS_PERIOD_S      60

/* Feeds de Adafruit IO: EXACTAMENTE 10 (límite de la cuenta gratuita).
 * Las claves deben existir en Adafruit IO tal cual.
 *
 * Lo que NO va a Adafruit IO (presión, cada sensor de suelo, modo
 * AUTO/MANUAL de cada actuador y la orden "todo a automático") solo está
 * disponible desde la app por BLE (características "datos" y "control"). */

/* Los feeds están dentro del grupo "Seed2Grow" de Adafruit IO, por eso su
 * key lleva el prefijo "seed2grow." (p. ej. seed2grow.temperatura).
 * Si algún día se crean fuera de un grupo, deja AIO_GROUP_PREFIX en "". */
#define AIO_GROUP_PREFIX        "seed2grow."

/* Datos (el ESP32 publica) - 4 */
#define FEED_TEMP               AIO_GROUP_PREFIX "temperatura"
#define FEED_HUM                AIO_GROUP_PREFIX "humedad"
#define FEED_LIGHT              AIO_GROUP_PREFIX "luz"
#define FEED_SOIL_AVG           AIO_GROUP_PREFIX "suelo-promedio"
/* Estado (el ESP32 publica) - 3 */
#define FEED_ST_PUMP            AIO_GROUP_PREFIX "estado-bomba"
#define FEED_ST_INJECTOR        AIO_GROUP_PREFIX "estado-inyector"
#define FEED_ST_EXTRACTOR       AIO_GROUP_PREFIX "estado-extractor"
/* Control (el ESP32 se suscribe) - 3 */
#define FEED_CTL_PUMP           AIO_GROUP_PREFIX "control-bomba"
#define FEED_CTL_INJECTOR       AIO_GROUP_PREFIX "control-inyector"
#define FEED_CTL_EXTRACTOR      AIO_GROUP_PREFIX "control-extractor"

/* ------------------------------------------------------------------ */
/* BLE                                                                */
/* ------------------------------------------------------------------ */
#define BLE_PASSKEY             123456        /* passkey fijo de 6 dígitos (¡cámbialo!) */
#define BLE_NOTIFY_PERIOD_MS    2000
#define BLE_MAX_WRITE_LEN       512
#define BLE_MSG_VISIBLE_S       30            /* tiempo que "error"/"ok" se muestra en estado */

/* ------------------------------------------------------------------ */
/* Pantalla                                                           */
/* ------------------------------------------------------------------ */
#define DISPLAY_PERIOD_MS       2000
/* Renglón de los 5 sensores de suelo que se desplaza (letrero de autobús) */
#define OLED_SOIL_LINE          3             /* renglón de la OLED (0..7)          */
#define OLED_SCROLL_STEP_MS     50            /* cada cuánto avanza el texto        */
#define OLED_SCROLL_PX          2             /* píxeles por paso (~40 px/s)        */
