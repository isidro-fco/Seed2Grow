package mx.uabc.seed2grow.ui

import java.util.Locale

/** Formatos de números para la interfaz (punto decimal, como en México). */
fun Float.unDecimal(): String = String.format(Locale.US, "%.1f", this)

fun minutosATexto(min: Int?): String = when {
    min == null -> "Todavía no ha regado"
    min < 1 -> "Hace menos de 1 min"
    min < 60 -> "Hace $min min"
    else -> "Hace ${min / 60} h ${min % 60} min"
}

/** Calidad de la señal a partir del RSSI. */
fun calidadSenal(rssi: Int): String = when {
    rssi >= -60 -> "Excelente"
    rssi >= -70 -> "Buena"
    rssi >= -80 -> "Regular"
    else -> "Débil"
}
