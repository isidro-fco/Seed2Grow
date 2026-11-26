package mx.uabc.seed2grow.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mx.uabc.seed2grow.data.model.ConfigEsp
import java.util.Locale

/*
 * Campos editables de la característica "config", con los MISMOS rangos que
 * valida el firmware (control_config_from_json en ESP32/main/control.c).
 * Validar aquí evita mandar algo que el ESP32 va a rechazar.
 */

enum class TipoCampo { ENTERO, DECIMAL, HORA }

enum class GrupoConfig(val titulo: String) {
    RIEGO("Riego"),
    EXTRACTOR("Extractor"),
    INYECTOR("Inyector"),
    SEGURIDAD("Alarma y protección"),
    RENOVACION("Renovación de aire"),
    LUZ("Horario de luz"),
    MANUAL("Modo manual"),
}

enum class CampoConfig(
    val clave: String,
    val etiqueta: String,
    val unidad: String,
    val tipo: TipoCampo,
    val min: Double,
    val max: Double,
    val grupo: GrupoConfig,
) {
    UMBRAL_SUELO("umbral_suelo", "Regar si el suelo baja de", "%", TipoCampo.ENTERO, 0.0, 100.0, GrupoConfig.RIEGO),
    RIEGO_MS("riego_ms", "Duración máx. automática", "ms", TipoCampo.ENTERO, 100.0, 60000.0, GrupoConfig.RIEGO),
    RIEGO_MANUAL_MAX("riego_manual_max_s", "Máximo del riego manual", "s", TipoCampo.ENTERO, 1.0, 60.0, GrupoConfig.RIEGO),
    ESPERA_RIEGO("espera_riego_s", "Tiempo mínimo entre riegos", "s", TipoCampo.ENTERO, 0.0, 86400.0, GrupoConfig.RIEGO),

    EXT_ON_T("ext_on_t", "Encender con T ≥", "°C", TipoCampo.DECIMAL, 0.0, 60.0, GrupoConfig.EXTRACTOR),
    EXT_OFF_T("ext_off_t", "Apagar con T <", "°C", TipoCampo.DECIMAL, 0.0, 60.0, GrupoConfig.EXTRACTOR),
    EXT_ON_H("ext_on_h", "Encender con HR ≥", "%", TipoCampo.DECIMAL, 0.0, 100.0, GrupoConfig.EXTRACTOR),
    EXT_OFF_H("ext_off_h", "Apagar con HR <", "%", TipoCampo.DECIMAL, 0.0, 100.0, GrupoConfig.EXTRACTOR),

    INY_ON_T("iny_on_t", "Encender con T ≥", "°C", TipoCampo.DECIMAL, 0.0, 60.0, GrupoConfig.INYECTOR),
    INY_OFF_T("iny_off_t", "Apagar con T <", "°C", TipoCampo.DECIMAL, 0.0, 60.0, GrupoConfig.INYECTOR),

    SEGURIDAD_T("seguridad_t", "Forzar ventiladores con T ≥", "°C", TipoCampo.DECIMAL, 25.0, 60.0, GrupoConfig.SEGURIDAD),
    ALARMA_T("alarma_t", "LED rojo de alarma con T ≥", "°C", TipoCampo.DECIMAL, 15.0, 60.0, GrupoConfig.SEGURIDAD),

    RENOV_INT("renov_int_min", "Cada", "min", TipoCampo.ENTERO, 1.0, 1440.0, GrupoConfig.RENOVACION),
    RENOV_DUR("renov_dur_s", "Durante", "s", TipoCampo.ENTERO, 5.0, 3600.0, GrupoConfig.RENOVACION),

    LUZ_INICIO("luz_inicio", "Inicio", "HH:MM", TipoCampo.HORA, 0.0, 0.0, GrupoConfig.LUZ),
    LUZ_FIN("luz_fin", "Fin", "HH:MM", TipoCampo.HORA, 0.0, 0.0, GrupoConfig.LUZ),

    MANUAL_MIN("manual_min", "Regresar solo a AUTO después de", "min", TipoCampo.ENTERO, 1.0, 1440.0, GrupoConfig.MANUAL);

    /** Valor actual del campo en la configuración leída del ESP32, como texto editable. */
    fun leer(c: ConfigEsp): String = when (this) {
        UMBRAL_SUELO -> c.umbralSuelo.toString()
        RIEGO_MS -> c.riegoMs.toString()
        RIEGO_MANUAL_MAX -> c.riegoManualMaxS.toString()
        ESPERA_RIEGO -> c.esperaRiegoS.toString()
        EXT_ON_T -> c.extOnT.unDecimal()
        EXT_OFF_T -> c.extOffT.unDecimal()
        EXT_ON_H -> c.extOnH.unDecimal()
        EXT_OFF_H -> c.extOffH.unDecimal()
        INY_ON_T -> c.inyOnT.unDecimal()
        INY_OFF_T -> c.inyOffT.unDecimal()
        SEGURIDAD_T -> c.seguridadT.unDecimal()
        ALARMA_T -> c.alarmaT.unDecimal()
        RENOV_INT -> c.renovIntMin.toString()
        RENOV_DUR -> c.renovDurS.toString()
        LUZ_INICIO -> c.luzInicio
        LUZ_FIN -> c.luzFin
        MANUAL_MIN -> c.manualMin.toString()
    }
}

private fun Float.unDecimal(): String = String.format(Locale.US, "%.1f", this)

/** Resultado de validar el formulario: errores por campo o el JSON listo para enviar. */
class ResultadoValidacion(
    val errores: Map<CampoConfig, String>,
    val errorGeneral: String?,
    val json: JsonObject?,
)

private val REGEX_HORA = Regex("""^([01]?\d|2[0-3]):([0-5]\d)$""")

/** Convierte "HH:MM" a minutos desde medianoche, o null si no es válida. */
fun minutosDeHora(texto: String): Int? {
    val m = REGEX_HORA.matchEntire(texto.trim()) ?: return null
    return m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
}

/**
 * Valida todos los campos (rango, tipo y coherencia entre ellos) y arma el
 * JSON parcial para "config". La calibración NO se incluye: se maneja con
 * los comandos calibrar_seco / calibrar_mojado.
 */
fun validarConfig(valores: Map<CampoConfig, String>, renovOn: Boolean): ResultadoValidacion {
    val errores = mutableMapOf<CampoConfig, String>()
    val numeros = mutableMapOf<CampoConfig, Double>()

    for (campo in CampoConfig.entries) {
        val texto = valores[campo].orEmpty().trim().replace(',', '.')
        when (campo.tipo) {
            TipoCampo.HORA -> if (minutosDeHora(texto) == null) errores[campo] = "Usa el formato HH:MM (00:00 a 23:59)"
            TipoCampo.ENTERO, TipoCampo.DECIMAL -> {
                val v = texto.toDoubleOrNull()
                when {
                    v == null -> errores[campo] = "Escribe un número"
                    campo.tipo == TipoCampo.ENTERO && v % 1.0 != 0.0 -> errores[campo] = "Debe ser un número entero"
                    v < campo.min || v > campo.max ->
                        errores[campo] = "Debe estar entre ${formatear(campo.min)} y ${formatear(campo.max)} ${campo.unidad}"
                    else -> numeros[campo] = v
                }
            }
        }
    }

    // Coherencia (las mismas reglas que el firmware)
    fun menor(apagar: CampoConfig, encender: CampoConfig, texto: String) {
        val a = numeros[apagar] ?: return
        val e = numeros[encender] ?: return
        if (a >= e) errores[apagar] = texto
    }
    menor(CampoConfig.EXT_OFF_T, CampoConfig.EXT_ON_T, "Debe ser menor que la temperatura de encendido")
    menor(CampoConfig.EXT_OFF_H, CampoConfig.EXT_ON_H, "Debe ser menor que la humedad de encendido")
    menor(CampoConfig.INY_OFF_T, CampoConfig.INY_ON_T, "Debe ser menor que la temperatura de encendido")

    val intervalo = numeros[CampoConfig.RENOV_INT]
    val duracion = numeros[CampoConfig.RENOV_DUR]
    if (intervalo != null && duracion != null && duracion >= intervalo * 60) {
        errores[CampoConfig.RENOV_DUR] = "Debe durar menos que el intervalo (${(intervalo * 60).toInt()} s)"
    }
    val ini = valores[CampoConfig.LUZ_INICIO]?.let(::minutosDeHora)
    val fin = valores[CampoConfig.LUZ_FIN]?.let(::minutosDeHora)
    if (ini != null && fin != null && ini == fin) {
        errores[CampoConfig.LUZ_FIN] = "El inicio y el fin no pueden ser iguales"
    }

    if (errores.isNotEmpty()) {
        return ResultadoValidacion(errores, "Revisa los campos marcados en rojo.", null)
    }

    val json = buildJsonObject {
        for (campo in CampoConfig.entries) {
            when (campo.tipo) {
                TipoCampo.HORA -> {
                    val m = minutosDeHora(valores[campo].orEmpty())!!
                    put(campo.clave, String.format(Locale.US, "%02d:%02d", m / 60, m % 60))
                }
                TipoCampo.ENTERO -> put(campo.clave, numeros.getValue(campo).toLong())
                TipoCampo.DECIMAL -> put(campo.clave, numeros.getValue(campo))
            }
        }
        put("renov_on", renovOn)
    }
    return ResultadoValidacion(emptyMap(), null, json)
}

private fun formatear(v: Double): String =
    if (v % 1.0 == 0.0) v.toLong().toString() else String.format(Locale.US, "%.1f", v)
