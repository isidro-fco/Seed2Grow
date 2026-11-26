package mx.uabc.seed2grow.data.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

/*
 * Modelos del contrato BLE con el ESP32.
 *
 * Todas las propiedades tienen valor por defecto y el parser ignora campos
 * desconocidos (ver Seed2GrowJson), así la app no truena si el firmware
 * agrega, quita o deja en null algún campo.
 *
 * Los nombres coinciden con el firmware real (ESP32/main/control.c). Con
 * @JsonNames también se aceptan los nombres alternativos del documento de
 * diseño (min_ultimo_riego, modo_cultivo, suelo_ok, wifi, mqtt).
 */

/** Estado de un actuador tal como lo reporta el ESP32. */
@Serializable
data class ActuadorEstado(
    val on: Boolean = false,
    val modo: String = "AUTO",
) {
    val esManual: Boolean get() = modo.equals("MANUAL", ignoreCase = true)
}

/** Característica "datos" (read + notify): lecturas y estados. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class DatosInvernadero(
    val temp: Float? = null,                 // °C, null si el BME280 no responde
    val hum: Float? = null,                  // %HR, null si es un BMP280
    val pres: Float? = null,                 // hPa
    val luz: Int? = null,                    // 0..100 %
    val suelo: List<Int?> = emptyList(),     // 5 sensores, null = desconectado
    @SerialName("suelo_prom") val sueloProm: Int? = null,
    @SerialName("suelo_ok") val sueloOk: List<Boolean>? = null,
    val bomba: ActuadorEstado = ActuadorEstado(),
    val inyector: ActuadorEstado = ActuadorEstado(),
    val extractor: ActuadorEstado = ActuadorEstado(),
    @SerialName("min_riego") @JsonNames("min_ultimo_riego") val minUltimoRiego: Int? = null,
    val riegos: Int = 0,
    @SerialName("regando_ms") val regandoMs: Long = 0,
    val proteccion: Boolean = false,
    val renovacion: Boolean = false,
    @SerialName("cultivo") @JsonNames("modo_cultivo") val modoCultivo: Boolean = false,
    @SerialName("error_sensor") val errorSensor: Boolean = false,
    // Opcionales: el firmware actual los reporta en "estado", no en "datos"
    val wifi: Boolean? = null,
    val mqtt: Boolean? = null,
) {
    /** Un sensor está conectado si tiene valor y (si existe) suelo_ok lo marca como válido. */
    fun sensorConectado(i: Int): Boolean =
        suelo.getOrNull(i) != null && (sueloOk?.getOrNull(i) ?: true)

    fun actuador(a: Actuador): ActuadorEstado = when (a) {
        Actuador.BOMBA -> bomba
        Actuador.INYECTOR -> inyector
        Actuador.EXTRACTOR -> extractor
        Actuador.TODOS -> bomba
    }
}

/** Característica "estado" (read + notify): red, MQTT, firmware y último resultado. */
@Serializable
data class EstadoEsp(
    val wifi: String = "desconocido",        // conectado | desconectado | sin_config
    val ssid: String = "",
    val ip: String = "",
    val rssi: Int? = null,
    val mqtt: String = "desconocido",        // conectado | desconectado | sin_config
    @SerialName("aio_user") val aioUser: String = "",  // usuario de Adafruit IO en uso (firmware >= 1.1.0)
    @SerialName("mqtt_pub") val mqttPub: Long = 0,
    @SerialName("mqtt_ack") val mqttAck: Long = 0,
    val fw: String = "",
    @SerialName("uptime_s") val uptimeS: Long = 0,
    val ok: String? = null,                  // resultado de la última escritura (30 s)
    val error: String? = null,               // motivo si el ESP32 rechazó la escritura
) {
    val wifiConectado: Boolean get() = wifi == "conectado"
    val mqttConectado: Boolean get() = mqtt == "conectado"
}

/** Característica "config" (read + write). Valores por defecto = los del firmware (ajustados para lentejas). */
@Serializable
data class ConfigEsp(
    @SerialName("umbral_suelo") val umbralSuelo: Int = 45,
    @SerialName("riego_ms") val riegoMs: Int = 2000,
    @SerialName("riego_manual_max_s") val riegoManualMaxS: Int = 10,
    @SerialName("espera_riego_s") val esperaRiegoS: Int = 900,
    @SerialName("ext_on_t") val extOnT: Float = 27f,
    @SerialName("ext_off_t") val extOffT: Float = 25.5f,
    @SerialName("ext_on_h") val extOnH: Float = 85f,
    @SerialName("ext_off_h") val extOffH: Float = 78f,
    @SerialName("iny_on_t") val inyOnT: Float = 29f,
    @SerialName("iny_off_t") val inyOffT: Float = 27.5f,
    @SerialName("seguridad_t") val seguridadT: Float = 34f,
    @SerialName("alarma_t") val alarmaT: Float = 30f,
    @SerialName("renov_on") val renovOn: Boolean = true,
    @SerialName("renov_int_min") val renovIntMin: Int = 20,
    @SerialName("renov_dur_s") val renovDurS: Int = 60,
    @SerialName("luz_inicio") val luzInicio: String = "06:00",
    @SerialName("luz_fin") val luzFin: String = "20:00",
    @SerialName("manual_min") val manualMin: Int = 30,
    @SerialName("cal_seco") val calSeco: List<Int> = List(5) { 4095 },
    @SerialName("cal_mojado") val calMojado: List<Int> = List(5) { 1500 },
)

/* ---------------------------- Órdenes que se escriben ---------------------------- */

/** Característica "control". `segundos` solo se manda con la acción "regar". */
@Serializable
data class OrdenControl(
    val actuador: String,
    val accion: String,
    val segundos: Int? = null,
)

@Serializable
data class CredencialesWifi(val ssid: String, val pass: String)

@Serializable
data class CredencialesAdafruit(val user: String, val key: String)

/** Actuadores con su clave en el JSON del ESP32. */
enum class Actuador(val clave: String, val nombre: String) {
    BOMBA("bomba", "Bomba"),
    INYECTOR("inyector", "Inyector"),
    EXTRACTOR("extractor", "Extractor"),
    TODOS("todos", "Todos"),
}

/** Acciones de los ventiladores en el selector de tres opciones. */
enum class AccionVentilador(val clave: String, val etiqueta: String) {
    AUTO("auto", "Auto"),
    ON("on", "Encendido"),
    OFF("off", "Apagado"),
}

/** Estado de la conexión BLE que se muestra en el indicador. */
enum class EstadoConexion(val etiqueta: String) {
    DESCONECTADO("Desconectado"),
    BUSCANDO("Buscando…"),
    CONECTANDO("Conectando…"),
    CONECTADO("Conectado"),
}

/** Resultado de un escaneo. */
data class DispositivoEncontrado(
    val direccion: String,
    val nombre: String,
    val rssi: Int,
)

/** Una muestra para la gráfica del panel. */
data class Muestra(
    val tiempoMs: Long,
    val temp: Float?,
    val hum: Float?,
    val suelo: Int?,
)
