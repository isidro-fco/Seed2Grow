package mx.uabc.seed2grow.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import mx.uabc.seed2grow.data.Seed2GrowRepository
import mx.uabc.seed2grow.data.model.Muestra
import mx.uabc.seed2grow.ui.theme.S2G
import mx.uabc.seed2grow.ui.theme.coloresGrafica

/**
 * Gráfica de línea de los últimos 10 minutos, dibujada con Canvas (sin librerías).
 * Humedad y suelo van en escala 0-100 %; la temperatura en 0-50 °C.
 */
@Composable
fun GraficaHistorial(muestras: List<Muestra>, modifier: Modifier = Modifier) {
    val colores = coloresGrafica()
    val colorRejilla = S2G.colores.border

    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Leyenda("Temperatura °C", colores.temperatura)
            Leyenda("Humedad %", colores.humedad)
            Leyenda("Suelo %", colores.suelo)
        }
        if (muestras.size < 2) {
            Text(
                "Reuniendo datos… la gráfica aparece tras unos segundos conectado.",
                style = S2G.textos.caption,
                color = S2G.colores.textMuted,
            )
            return@Column
        }
        Canvas(Modifier.fillMaxWidth().height(130.dp)) {
            val linea = 1.dp.toPx()
            val alto = size.height - linea
            val fin = muestras.last().tiempoMs
            val inicio = fin - Seed2GrowRepository.VENTANA_HISTORIAL_MS
            fun x(t: Long) = size.width * ((t - inicio).toFloat() / Seed2GrowRepository.VENTANA_HISTORIAL_MS)
            fun yPct(v: Float) = alto * (1f - (v / 100f).coerceIn(0f, 1f))
            fun yTemp(v: Float) = alto * (1f - (v / 50f).coerceIn(0f, 1f))

            // Rejilla: 5 líneas horizontales cada 30 dp (como en el diseño)
            for (i in 0..4) {
                val y = alto * i / 4f
                drawLine(colorRejilla, Offset(0f, y), Offset(size.width, y), strokeWidth = linea)
            }
            serie(muestras, { it.suelo?.toFloat() }, ::x, ::yPct, colores.suelo)
            serie(muestras, { it.hum }, ::x, ::yPct, colores.humedad)
            serie(muestras, { it.temp }, ::x, ::yTemp, colores.temperatura)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("−10 min", "−5 min", "ahora").forEach {
                Text(it, style = S2G.textos.caption, color = S2G.colores.textSubtle)
            }
        }
    }
}

/** Dibuja una serie; los huecos (valor null) cortan la línea. */
private fun DrawScope.serie(
    muestras: List<Muestra>,
    valor: (Muestra) -> Float?,
    x: (Long) -> Float,
    y: (Float) -> Float,
    color: Color,
) {
    val path = Path()
    var dibujando = false
    for (m in muestras) {
        val v = valor(m)
        if (v == null) {
            dibujando = false
            continue
        }
        if (dibujando) path.lineTo(x(m.tiempoMs), y(v)) else path.moveTo(x(m.tiempoMs), y(v))
        dibujando = true
    }
    drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

@Composable
private fun Leyenda(texto: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Text(texto, style = S2G.textos.caption, color = S2G.colores.textMuted)
    }
}
