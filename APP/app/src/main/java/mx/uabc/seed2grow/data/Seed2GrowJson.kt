package mx.uabc.seed2grow.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

/**
 * Configuración de JSON compartida.
 * - ignoreUnknownKeys: si el firmware agrega campos, no truena.
 * - coerceInputValues: un null en un campo no nulo usa el valor por defecto.
 * - explicitNulls = false / encodeDefaults = false: al escribir, los campos
 *   nulos o con su valor por defecto no se mandan (p. ej. "segundos").
 */
@OptIn(ExperimentalSerializationApi::class)
val Seed2GrowJson: Json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = false
    isLenient = true
}
