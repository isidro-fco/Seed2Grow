package mx.uabc.seed2grow.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import mx.uabc.seed2grow.R
import mx.uabc.seed2grow.data.model.AccionVentilador
import mx.uabc.seed2grow.data.model.Actuador
import mx.uabc.seed2grow.data.model.ActuadorEstado
import mx.uabc.seed2grow.data.model.DatosInvernadero
import mx.uabc.seed2grow.data.model.EstadoConexion
import mx.uabc.seed2grow.ui.components.Acento
import mx.uabc.seed2grow.ui.components.Aviso
import mx.uabc.seed2grow.ui.components.BarraProgreso
import mx.uabc.seed2grow.ui.components.Boton
import mx.uabc.seed2grow.ui.components.BotonIcono
import mx.uabc.seed2grow.ui.components.Deslizador
import mx.uabc.seed2grow.ui.components.EncabezadoTarjeta
import mx.uabc.seed2grow.ui.components.IconoS2G
import mx.uabc.seed2grow.ui.components.Nota
import mx.uabc.seed2grow.ui.components.PildoraEstado
import mx.uabc.seed2grow.ui.components.Segmentado
import mx.uabc.seed2grow.ui.components.Tarjeta
import mx.uabc.seed2grow.ui.components.TipoBoton
import mx.uabc.seed2grow.ui.theme.S2G
import mx.uabc.seed2grow.ui.unDecimal
import mx.uabc.seed2grow.viewmodel.AppViewModelProvider
import mx.uabc.seed2grow.viewmodel.ControlViewModel
import kotlin.math.roundToInt

/** Control de bomba y ventiladores. Siempre muestra el estado REAL de "datos". */
@Composable
fun ControlScreen(vm: ControlViewModel = viewModel(factory = AppViewModelProvider.Factory)) {
    val datos by vm.datos.collectAsStateWithLifecycle()
    val config by vm.config.collectAsStateWithLifecycle()
    val pendientes by vm.pendientes.collectAsStateWithLifecycle()
    val conexion by vm.estadoConexion.collectAsStateWithLifecycle()
    val conectado = conexion == EstadoConexion.CONECTADO

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!conectado) Aviso("Sin conexión con el invernadero: los controles están desactivados.")
        val d = datos
        if (d == null) {
            Text("Esperando datos del invernadero…", style = S2G.textos.body, color = S2G.colores.textMuted)
            return@Column
        }
        if (d.proteccion) {
            Aviso("Protección por temperatura activa: los dos ventiladores están forzados a ENCENDIDO aunque estén en manual.")
        }
        if (d.renovacion) {
            Aviso("Renovación de aire en curso (los ventiladores en AUTO están encendidos).", esAdvertencia = false)
        }

        val cfg = config
        TarjetaVentilador(
            titulo = "Inyector",
            descripcion = "Ventilador 1 · mete aire fresco",
            acento = Acento.HUMEDAD,
            reglaAuto = cfg?.let { "En AUTO enciende con T ≥ ${it.inyOnT.unDecimal()} °C" },
            estado = d.inyector,
            pendiente = Actuador.INYECTOR in pendientes,
            habilitado = conectado,
            onAccion = { vm.ventilador(Actuador.INYECTOR, it) },
        )
        TarjetaVentilador(
            titulo = "Extractor",
            descripcion = "Ventilador 2 · saca aire caliente o húmedo",
            acento = Acento.TEMPERATURA,
            reglaAuto = cfg?.let { "En AUTO enciende con T ≥ ${it.extOnT.unDecimal()} °C o HR ≥ ${it.extOnH.unDecimal()} %" },
            estado = d.extractor,
            pendiente = Actuador.EXTRACTOR in pendientes,
            habilitado = conectado,
            onAccion = { vm.ventilador(Actuador.EXTRACTOR, it) },
        )
        TarjetaBomba(
            d = d,
            maxSegundos = cfg?.riegoManualMaxS ?: 10,
            pendiente = Actuador.BOMBA in pendientes,
            habilitado = conectado,
            onRegar = vm::regar,
            onDetener = vm::detenerBomba,
            onAuto = vm::bombaAuto,
        )

        val todosPendientes = pendientes.isNotEmpty()
        Boton(
            "Todo a automático",
            onClick = vm::todoAutomatico,
            tipo = TipoBoton.TONAL,
            habilitado = conectado,
            cargando = todosPendientes,
            modifier = Modifier.fillMaxWidth(),
        )
        Nota(
            titulo = "App (BLE) vs. Adafruit IO",
            texto = "“Todo a automático” y AUTO/MANUAL por actuador solo existen en la app. Desde Adafruit IO " +
                "puedes regar y encender, apagar o poner en AUTO cada ventilador.",
        )
    }
}

@Composable
private fun TarjetaVentilador(
    titulo: String,
    descripcion: String,
    acento: Acento,
    reglaAuto: String?,
    estado: ActuadorEstado,
    pendiente: Boolean,
    habilitado: Boolean,
    onAccion: (AccionVentilador) -> Unit,
) {
    // Opción seleccionada = estado real reportado por el ESP32
    val seleccion = when {
        !estado.esManual -> AccionVentilador.AUTO
        estado.on -> AccionVentilador.ON
        else -> AccionVentilador.OFF
    }
    Tarjeta {
        EncabezadoTarjeta(R.drawable.ic_fan, acento, titulo, descripcion, girando = estado.on) {
            PildoraEstado(if (estado.on) "Girando" else "Detenido", activo = estado.on)
        }
        Segmentado(
            opciones = AccionVentilador.entries,
            seleccion = seleccion,
            etiqueta = { it.etiqueta },
            onSeleccion = onAccion,
            habilitado = habilitado && !pendiente,
        )
        if (pendiente) {
            BarraProgreso()
            Text("Esperando confirmación del invernadero…", style = S2G.textos.caption, color = S2G.colores.textMuted)
        } else if (reglaAuto != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconoS2G(R.drawable.ic_auto, S2G.colores.textSubtle, 16.dp)
                Text(reglaAuto, style = S2G.textos.caption, color = S2G.colores.textMuted, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun TarjetaBomba(
    d: DatosInvernadero,
    maxSegundos: Int,
    pendiente: Boolean,
    habilitado: Boolean,
    onRegar: (Int) -> Unit,
    onDetener: () -> Unit,
    onAuto: () -> Unit,
) {
    val c = S2G.colores
    val max = maxSegundos.coerceAtLeast(1)
    var segundos by rememberSaveable { mutableFloatStateOf(3f) }
    val valor = segundos.coerceIn(1f, max.toFloat())
    val n = valor.roundToInt()
    var confirmar by remember { mutableStateOf(false) }
    val activo = habilitado && !pendiente

    Tarjeta {
        EncabezadoTarjeta(R.drawable.ic_drop, Acento.HUMEDAD, "Bomba de agua", "Riego manual temporizado") {
            PildoraEstado((if (d.bomba.on) "Regando" else "Apagada") + " · ${d.bomba.modo}", activo = d.bomba.on)
        }

        if (d.bomba.on) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.humidityContainer).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Quedan ${(d.regandoMs / 1000f).unDecimal()} s. El invernadero la apaga solo al terminar.",
                    style = S2G.textos.label,
                    color = c.text,
                )
                BarraProgreso()
            }
            Boton("Detener", onClick = onDetener, tipo = TipoBoton.PELIGRO, habilitado = activo, cargando = pendiente, modifier = Modifier.fillMaxWidth())
        } else {
            // Selector de duración: − [ N s ] +
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surface2).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BotonIcono(R.drawable.ic_minus, "Menos tiempo", { segundos = (n - 1).coerceAtLeast(1).toFloat() }, habilitado = activo && n > 1)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("$n", style = S2G.textos.display, color = c.text, modifier = Modifier.alignByBaseline())
                        Text("s", style = S2G.textos.title, color = c.textMuted, modifier = Modifier.alignByBaseline())
                    }
                    Text("Duración del riego", style = S2G.textos.caption, color = c.textMuted)
                }
                BotonIcono(R.drawable.ic_plus, "Más tiempo", { segundos = (n + 1).coerceAtMost(max).toFloat() }, habilitado = activo && n < max)
            }
            if (max > 1) {
                Column {
                    Deslizador(
                        valor = valor,
                        onCambio = { segundos = it },
                        rango = 1f..max.toFloat(),
                        pasos = (max - 2).coerceAtLeast(0),
                        habilitado = activo,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("1 s", style = S2G.textos.caption, color = c.textSubtle)
                        Text("Máx. $max s", style = S2G.textos.caption, color = c.textSubtle)
                    }
                }
            }
            Boton(
                "Regar $n ${if (n == 1) "segundo" else "segundos"}",
                onClick = { confirmar = true },
                habilitado = activo,
                cargando = pendiente,
                modifier = Modifier.fillMaxWidth(),
            )
            if (d.bomba.esManual) {
                Boton("Volver a AUTO", onClick = onAuto, tipo = TipoBoton.CONTORNO, habilitado = activo, modifier = Modifier.fillMaxWidth())
                Text(
                    "En MANUAL el riego automático está desactivado hasta volver a AUTO (o hasta que pase el tiempo de regreso).",
                    style = S2G.textos.caption,
                    color = c.textMuted,
                )
            }
        }
        Text("La bomba nunca queda encendida indefinidamente.", style = S2G.textos.caption, color = c.textMuted)
    }

    if (confirmar) {
        AlertDialog(
            onDismissRequest = { confirmar = false },
            title = { Text("¿Regar $n segundos?") },
            text = { Text("La bomba se encenderá $n s y después se apagará sola.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmar = false
                    onRegar(n)
                }) { Text("Regar") }
            },
            dismissButton = {
                TextButton(onClick = { confirmar = false }) { Text("Cancelar") }
            },
        )
    }
}
