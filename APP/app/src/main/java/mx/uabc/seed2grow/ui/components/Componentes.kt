package mx.uabc.seed2grow.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mx.uabc.seed2grow.R
import mx.uabc.seed2grow.data.model.EstadoConexion
import mx.uabc.seed2grow.ui.theme.S2G

/* ======================================================================= */
/* Acentos: cada medición tiene un color y su fondo suave ("container")   */
/* ======================================================================= */

enum class Acento { PRIMARIO, TEMPERATURA, HUMEDAD, PRESION, LUZ, SUELO, PELIGRO, NEUTRO }

/** (color fuerte, fondo suave) de un acento. */
@Composable
fun coloresAcento(a: Acento): Pair<Color, Color> {
    val c = S2G.colores
    return when (a) {
        Acento.PRIMARIO -> c.primary to c.primaryContainer
        Acento.TEMPERATURA -> c.temp to c.tempContainer
        Acento.HUMEDAD -> c.humidity to c.humidityContainer
        Acento.PRESION -> c.pressure to c.pressureContainer
        Acento.LUZ -> c.light to c.lightContainer
        Acento.SUELO -> c.soil to c.soilContainer
        Acento.PELIGRO -> c.danger to c.dangerContainer
        Acento.NEUTRO -> c.textMuted to c.surface2
    }
}

/** Ícono del diseño (vector de trazo) teñido con [tinte]. */
@Composable
fun IconoS2G(@DrawableRes id: Int, tinte: Color, tamano: Dp = 20.dp, modifier: Modifier = Modifier, descripcion: String? = null) {
    Icon(painterResource(id), contentDescription = descripcion, tint = tinte, modifier = modifier.size(tamano))
}

/** Ícono dentro de un cuadro redondeado del color suave del acento. */
@Composable
fun CajaIcono(
    @DrawableRes id: Int,
    acento: Acento,
    modifier: Modifier = Modifier,
    tamano: Dp = 20.dp,
    relleno: Dp = 8.dp,
    radio: Dp = 12.dp,
    girando: Boolean = false,
) {
    val (color, fondo) = coloresAcento(acento)
    Box(modifier.clip(RoundedCornerShape(radio)).background(fondo).padding(relleno)) {
        IconoS2G(id, color, tamano, Modifier.rotate(if (girando) anguloGiro() else 0f))
    }
}

@Composable
private fun anguloGiro(): Float {
    val t = rememberInfiniteTransition(label = "giro")
    val a by t.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "angulo")
    return a
}

/* ======================================================================= */
/* Tarjetas                                                                */
/* ======================================================================= */

/** Tarjeta base del diseño: superficie blanca, borde de 1 dp y esquinas de 22 dp. */
@Composable
fun Tarjeta(
    modifier: Modifier = Modifier,
    fondo: Color = S2G.colores.surface,
    borde: Boolean = true,
    radio: Dp = 22.dp,
    relleno: PaddingValues = PaddingValues(18.dp),
    espacio: Dp = 14.dp,
    contenido: @Composable ColumnScope.() -> Unit,
) {
    val forma = RoundedCornerShape(radio)
    Column(
        modifier
            .fillMaxWidth()
            .clip(forma)
            .background(fondo)
            .then(if (borde) Modifier.border(1.dp, S2G.colores.border, forma) else Modifier)
            .padding(relleno),
        verticalArrangement = Arrangement.spacedBy(espacio),
        content = contenido,
    )
}

/** Encabezado de tarjeta: ícono con fondo de color, título, subtítulo y algo opcional a la derecha. */
@Composable
fun EncabezadoTarjeta(
    @DrawableRes icono: Int,
    acento: Acento,
    titulo: String,
    subtitulo: String? = null,
    girando: Boolean = false,
    derecha: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        CajaIcono(icono, acento, girando = girando)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(titulo, style = S2G.textos.title, color = S2G.colores.text)
            if (subtitulo != null) Text(subtitulo, style = S2G.textos.caption, color = S2G.colores.textMuted)
        }
        derecha?.invoke(this)
    }
}

/** Título de sección en mayúsculas ("AUTOMATIZACIÓN", "SENSORES"...). */
@Composable
fun TituloSeccion(texto: String, modifier: Modifier = Modifier, derecha: (@Composable RowScope.() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 4.dp, top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(texto.uppercase(), style = S2G.textos.overline, color = S2G.colores.textMuted, modifier = Modifier.weight(1f))
        derecha?.invoke(this)
    }
}

/** Fila "etiqueta ........ valor" con el divisor opcional debajo. */
@Composable
fun FilaInfo(etiqueta: String, valor: String, colorValor: Color = S2G.colores.text, divisor: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(etiqueta, style = S2G.textos.body, color = S2G.colores.textMuted)
        Text(valor, style = S2G.textos.bodyStrong, color = colorValor, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
    if (divisor) Divisor()
}

@Composable
fun Divisor(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(S2G.colores.border))
}

/** Insignia pequeña ("BLE", "Adafruit IO", "1 encontrado"). */
@Composable
fun Insignia(texto: String, modifier: Modifier = Modifier) {
    Text(
        texto,
        style = S2G.textos.caption,
        color = S2G.colores.textMuted,
        maxLines = 1,
        modifier = modifier.clip(CircleShape).background(S2G.colores.surface2).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** Píldora de estado con punto de color ("Detenido", "Apagada · AUTO"). */
@Composable
fun PildoraEstado(texto: String, activo: Boolean, modifier: Modifier = Modifier) {
    val c = S2G.colores
    Row(
        modifier.clip(CircleShape).background(if (activo) c.primaryContainer else c.surface2).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(7.dp).background(if (activo) c.primary else c.textSubtle, CircleShape))
        Text(texto, style = S2G.textos.caption, color = if (activo) c.onPrimaryContainer else c.textMuted, maxLines = 1)
    }
}

/** Nota con ícono sobre fondo gris o de color (avisos, ayuda). */
@Composable
fun Nota(
    texto: String,
    modifier: Modifier = Modifier,
    titulo: String? = null,
    @DrawableRes icono: Int = R.drawable.ic_info,
    acento: Acento = Acento.PRIMARIO,
    fondo: Color? = null,
    accion: (@Composable () -> Unit)? = null,
) {
    val (color, suave) = coloresAcento(acento)
    val c = S2G.colores
    val fondoFinal = fondo ?: if (acento == Acento.PELIGRO) suave else c.surface2
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(fondoFinal).padding(18.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconoS2G(icono, color)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (titulo != null) Text(titulo, style = S2G.textos.label, color = c.text)
            Text(texto, style = S2G.textos.caption, color = if (acento == Acento.PELIGRO) c.text else c.textMuted)
            accion?.invoke()
        }
    }
}

/** Aviso destacado (advertencia o información), usado arriba de las pantallas. */
@Composable
fun Aviso(texto: String, modifier: Modifier = Modifier, esAdvertencia: Boolean = true) {
    Nota(
        texto = texto,
        modifier = modifier,
        icono = if (esAdvertencia) R.drawable.ic_alert else R.drawable.ic_info,
        acento = if (esAdvertencia) Acento.PELIGRO else Acento.PRIMARIO,
    )
}

/* ======================================================================= */
/* Botones y controles                                                     */
/* ======================================================================= */

enum class TipoBoton { PRIMARIO, TONAL, CONTORNO, PELIGRO }

/** Botón del diseño: esquinas de 16 dp, texto Body Strong. */
@Composable
fun Boton(
    texto: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tipo: TipoBoton = TipoBoton.PRIMARIO,
    habilitado: Boolean = true,
    cargando: Boolean = false,
    compacto: Boolean = false,
) {
    val c = S2G.colores
    val (fondo, frente) = when (tipo) {
        TipoBoton.PRIMARIO -> c.primary to c.onPrimary
        TipoBoton.TONAL -> c.primaryContainer to c.onPrimaryContainer
        TipoBoton.CONTORNO -> Color.Transparent to c.primary
        TipoBoton.PELIGRO -> c.dangerContainer to c.danger
    }
    Surface(
        onClick = onClick,
        enabled = habilitado && !cargando,
        shape = RoundedCornerShape(16.dp),
        color = fondo,
        contentColor = frente,
        border = if (tipo == TipoBoton.CONTORNO) BorderStroke(1.5.dp, c.border) else null,
        modifier = modifier.alpha(if (habilitado) 1f else 0.45f),
    ) {
        Row(
            Modifier.padding(horizontal = if (compacto) 16.dp else 20.dp, vertical = if (compacto) 10.dp else 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (cargando) {
                CircularProgressIndicator(Modifier.size(16.dp), color = frente, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
            }
            Text(texto, style = S2G.textos.bodyStrong, color = frente, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Botón redondo con ícono (− / + del riego, flecha de regreso). */
@Composable
fun BotonIcono(
    @DrawableRes icono: Int,
    descripcion: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    habilitado: Boolean = true,
    conFondo: Boolean = true,
    tamano: Dp = 20.dp,
) {
    val c = S2G.colores
    Box(
        modifier
            .clip(CircleShape)
            .then(if (conFondo) Modifier.background(c.surface).border(1.dp, c.border, CircleShape) else Modifier)
            .clickable(enabled = habilitado, role = Role.Button, onClick = onClick)
            .alpha(if (habilitado) 1f else 0.4f)
            .padding(10.dp),
    ) {
        IconoS2G(icono, c.text, tamano, descripcion = descripcion)
    }
}

/** Selector segmentado (Auto / Encendido / Apagado). */
@Composable
fun <T> Segmentado(
    opciones: List<T>,
    seleccion: T?,
    etiqueta: (T) -> String,
    onSeleccion: (T) -> Unit,
    modifier: Modifier = Modifier,
    habilitado: Boolean = true,
) {
    val c = S2G.colores
    Row(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(c.surface2)
            .padding(4.dp)
            .alpha(if (habilitado) 1f else 0.5f),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        opciones.forEach { o ->
            val activo = o == seleccion
            val forma = RoundedCornerShape(10.dp)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(if (activo) Modifier.shadow(1.dp, forma).background(c.surface, forma) else Modifier)
                    .clip(forma)
                    .clickable(enabled = habilitado && !activo, role = Role.RadioButton) { onSeleccion(o) },
                contentAlignment = Alignment.Center,
            ) {
                Text(etiqueta(o), style = S2G.textos.label, color = if (activo) c.primary else c.textMuted, maxLines = 1)
            }
        }
    }
}

/** Interruptor con los colores del diseño. */
@Composable
fun Interruptor(activo: Boolean, onCambio: (Boolean) -> Unit, habilitado: Boolean = true) {
    val c = S2G.colores
    Switch(
        checked = activo,
        onCheckedChange = onCambio,
        enabled = habilitado,
        colors = SwitchDefaults.colors(
            checkedTrackColor = c.primary,
            checkedThumbColor = c.onPrimary,
            checkedBorderColor = c.primary,
            uncheckedTrackColor = c.surface2,
            uncheckedThumbColor = c.textSubtle,
            uncheckedBorderColor = c.border,
        ),
    )
}

/** Deslizador con el color de humedad (duración del riego). */
@Composable
fun Deslizador(
    valor: Float,
    onCambio: (Float) -> Unit,
    rango: ClosedFloatingPointRange<Float>,
    pasos: Int,
    habilitado: Boolean = true,
) {
    val c = S2G.colores
    Slider(
        value = valor,
        onValueChange = onCambio,
        valueRange = rango,
        steps = pasos,
        enabled = habilitado,
        colors = SliderDefaults.colors(
            thumbColor = c.humidity,
            activeTrackColor = c.humidity,
            inactiveTrackColor = c.surface2,
            activeTickColor = c.humidityContainer,
            inactiveTickColor = c.textSubtle,
        ),
    )
}

@Composable
fun BarraProgreso(modifier: Modifier = Modifier) {
    LinearProgressIndicator(
        modifier.fillMaxWidth().clip(CircleShape),
        color = S2G.colores.primary,
        trackColor = S2G.colores.surface2,
    )
}

/* ======================================================================= */
/* Campos de texto                                                         */
/* ======================================================================= */

/**
 * Campo del diseño ("SettingField"): etiqueta arriba y caja gris con el valor
 * y la unidad. Si hay [error], el borde se pone rojo y el mensaje va abajo.
 */
@Composable
fun CampoAjuste(
    etiqueta: String,
    valor: String,
    onCambio: (String) -> Unit,
    modifier: Modifier = Modifier,
    unidad: String? = null,
    error: String? = null,
    habilitado: Boolean = true,
    teclado: KeyboardOptions = KeyboardOptions.Default,
    transformacion: VisualTransformation = VisualTransformation.None,
    marcador: String? = null,
    derecha: (@Composable () -> Unit)? = null,
) {
    val c = S2G.colores
    val forma = RoundedCornerShape(14.dp)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(etiqueta, style = S2G.textos.caption, color = c.textMuted)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(forma)
                .background(c.surface2)
                .border(if (error != null) 1.5.dp else 1.dp, if (error != null) c.danger else c.border, forma)
                .padding(horizontal = 14.dp, vertical = if (derecha != null) 4.dp else 12.dp)
                .alpha(if (habilitado) 1f else 0.6f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.weight(1f)) {
                if (valor.isEmpty() && marcador != null) {
                    Text(marcador, style = S2G.textos.bodyStrong, color = c.textSubtle, maxLines = 1)
                }
                BasicTextField(
                    value = valor,
                    onValueChange = onCambio,
                    enabled = habilitado,
                    singleLine = true,
                    textStyle = S2G.textos.bodyStrong.copy(color = c.text),
                    cursorBrush = SolidColor(c.primary),
                    keyboardOptions = teclado,
                    visualTransformation = transformacion,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (unidad != null) Text(unidad, style = S2G.textos.label, color = c.textSubtle, maxLines = 1)
            derecha?.invoke()
        }
        if (error != null) Text(error, style = S2G.textos.caption, color = c.danger)
    }
}

/* ======================================================================= */
/* Medición, sensor de suelo y señal                                       */
/* ======================================================================= */

/** Mosaico de una medición (Temperatura, Humedad, Presión, Luz). */
@Composable
fun TarjetaMetrica(
    titulo: String,
    @DrawableRes icono: Int,
    acento: Acento,
    valor: String,
    unidad: String,
    pista: String,
    modifier: Modifier = Modifier,
) {
    Tarjeta(modifier, relleno = PaddingValues(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            CajaIcono(icono, acento, relleno = 7.dp)
            Text(titulo, style = S2G.textos.label, color = S2G.colores.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
            Text(valor, style = S2G.textos.value, color = S2G.colores.text, maxLines = 1, modifier = Modifier.alignByBaseline())
            Text(unidad, style = S2G.textos.bodyStrong, color = S2G.colores.textMuted, maxLines = 1, modifier = Modifier.alignByBaseline())
        }
        Text(pista, style = S2G.textos.caption, color = S2G.colores.textSubtle, minLines = 2, maxLines = 2)
    }
}

/** Fila de un sensor de suelo: "S1  [██████░░]  80 %". */
@Composable
fun FilaSensor(nombre: String, porcentaje: Int?, conectado: Boolean) {
    val c = S2G.colores
    Row(
        Modifier.fillMaxWidth().height(24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(nombre, style = S2G.textos.label, color = c.textMuted, modifier = Modifier.width(24.dp))
        Box(Modifier.weight(1f).height(10.dp).clip(CircleShape).background(c.soilContainer)) {
            val p = if (conectado && porcentaje != null) (porcentaje / 100f).coerceIn(0f, 1f) else 0f
            if (p > 0f) Box(Modifier.fillMaxWidth(p).fillMaxHeight().clip(CircleShape).background(c.soil))
        }
        Text(
            if (conectado && porcentaje != null) "$porcentaje %" else "--",
            style = S2G.textos.label,
            color = if (conectado) c.text else c.danger,
            textAlign = TextAlign.End,
            modifier = Modifier.width(48.dp),
        )
    }
}

/** Barras de señal (1 a 4) según el RSSI. */
@Composable
fun BarrasSenal(rssi: Int, modifier: Modifier = Modifier) {
    val nivel = when {
        rssi >= -60 -> 4
        rssi >= -70 -> 3
        rssi >= -80 -> 2
        else -> 1
    }
    val c = S2G.colores
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        listOf(6, 10, 14, 18).forEachIndexed { i, alto ->
            Box(
                Modifier.width(4.dp).height(alto.dp).clip(RoundedCornerShape(2.dp))
                    .background(if (i < nivel) c.primary else c.border),
            )
        }
    }
}

/* ======================================================================= */
/* Barra superior, chip de conexión y navegación inferior                  */
/* ======================================================================= */

/** Chip con el estado de la conexión BLE; al tocarlo abre "Conexión". */
@Composable
fun ChipConexion(estado: EstadoConexion, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = S2G.colores
    val (fondo, frente, punto) = when (estado) {
        EstadoConexion.CONECTADO -> Triple(c.primaryContainer, c.onPrimaryContainer, c.primary)
        EstadoConexion.DESCONECTADO -> Triple(c.dangerContainer, c.danger, c.danger)
        else -> Triple(c.surface2, c.textMuted, c.textMuted)
    }
    Row(
        modifier
            .clip(CircleShape)
            .background(fondo)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 12.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (estado == EstadoConexion.BUSCANDO || estado == EstadoConexion.CONECTANDO) {
            CircularProgressIndicator(Modifier.size(10.dp), color = punto, strokeWidth = 1.5.dp)
        } else {
            Box(Modifier.size(8.dp).background(punto, CircleShape))
        }
        Text(estado.etiqueta, style = S2G.textos.label, color = frente, maxLines = 1)
        IconoS2G(R.drawable.ic_bt, frente, 14.dp)
    }
}

/** Barra superior: "SEED2GROW" en verde y el título grande; flecha opcional para regresar. */
@Composable
fun BarraSuperior(
    supertitulo: String,
    titulo: String,
    modifier: Modifier = Modifier,
    onRegresar: (() -> Unit)? = null,
    derecha: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .background(S2G.colores.bg)
            .statusBarsPadding()
            .padding(start = if (onRegresar != null) 8.dp else 20.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (onRegresar != null) {
            BotonIcono(R.drawable.ic_back, "Regresar", onRegresar, conFondo = false, tamano = 22.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(supertitulo.uppercase(), style = S2G.textos.overline, color = S2G.colores.primary)
            Text(titulo, style = S2G.textos.headline, color = S2G.colores.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        derecha?.invoke()
    }
}

/** Una pestaña de la barra inferior. */
data class ItemNavegacion(val ruta: String, val titulo: String, @DrawableRes val icono: Int)

/** Barra de navegación inferior del diseño (indicador en forma de píldora). */
@Composable
fun BarraNavegacion(items: List<ItemNavegacion>, rutaActual: String?, onSeleccion: (String) -> Unit) {
    val c = S2G.colores
    Column(Modifier.fillMaxWidth().background(c.nav)) {
        Divisor()
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 16.dp),
        ) {
            items.forEach { item ->
                val activo = item.ruta == rutaActual
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(role = Role.Tab) { onSeleccion(item.ruta) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(if (activo) c.primaryContainer else Color.Transparent)
                            .padding(horizontal = 20.dp, vertical = 5.dp),
                    ) {
                        IconoS2G(item.icono, if (activo) c.onPrimaryContainer else c.textMuted, 22.dp)
                    }
                    Text(
                        item.titulo,
                        style = if (activo) S2G.textos.label else S2G.textos.caption,
                        color = if (activo) c.text else c.textMuted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
