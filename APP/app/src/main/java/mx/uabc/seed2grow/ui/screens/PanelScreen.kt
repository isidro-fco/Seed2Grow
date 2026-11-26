package mx.uabc.seed2grow.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import mx.uabc.seed2grow.R
import mx.uabc.seed2grow.data.model.ConfigEsp
import mx.uabc.seed2grow.data.model.DatosInvernadero
import mx.uabc.seed2grow.data.model.EstadoConexion
import mx.uabc.seed2grow.data.model.EstadoEsp
import mx.uabc.seed2grow.ui.components.Acento
import mx.uabc.seed2grow.ui.components.Aviso
import mx.uabc.seed2grow.ui.components.EncabezadoTarjeta
import mx.uabc.seed2grow.ui.components.FilaInfo
import mx.uabc.seed2grow.ui.components.FilaSensor
import mx.uabc.seed2grow.ui.components.GraficaHistorial
import mx.uabc.seed2grow.ui.components.IconoS2G
import mx.uabc.seed2grow.ui.components.Insignia
import mx.uabc.seed2grow.ui.components.Tarjeta
import mx.uabc.seed2grow.ui.components.TarjetaMetrica
import mx.uabc.seed2grow.ui.minutosATexto
import mx.uabc.seed2grow.ui.theme.S2G
import mx.uabc.seed2grow.ui.unDecimal
import mx.uabc.seed2grow.viewmodel.AppViewModelProvider
import mx.uabc.seed2grow.viewmodel.PanelViewModel

/** Pantalla principal: estado general, lecturas, suelo, gráfica y conectividad. */
@Composable
fun PanelScreen(vm: PanelViewModel = viewModel(factory = AppViewModelProvider.Factory)) {
    val datos by vm.datos.collectAsStateWithLifecycle()
    val estado by vm.estado.collectAsStateWithLifecycle()
    val historial by vm.historial.collectAsStateWithLifecycle()
    val conexion by vm.estadoConexion.collectAsStateWithLifecycle()
    val config by vm.config.collectAsStateWithLifecycle()

    val d = datos
    if (d == null) {
        EsperandoDatos(conexion)
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (conexion != EstadoConexion.CONECTADO) {
            Aviso("Sin conexión: se muestran los últimos datos recibidos.")
        }

        TarjetaResumen(d, estado)
        Metricas(d, config)
        TarjetaSuelo(d)

        Tarjeta {
            EncabezadoTarjeta(R.drawable.ic_chart, Acento.HUMEDAD, "Últimos 10 minutos")
            GraficaHistorial(historial, Modifier.fillMaxWidth())
        }

        TarjetaConectividad(d, estado)
    }
}

@Composable
private fun EsperandoDatos(conexion: EstadoConexion) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (conexion != EstadoConexion.DESCONECTADO) {
            CircularProgressIndicator(color = S2G.colores.primary, trackColor = S2G.colores.surface2)
        } else {
            Box(Modifier.clip(RoundedCornerShape(26.dp)).background(S2G.colores.primaryContainer).padding(18.dp)) {
                IconoS2G(R.drawable.ic_sprout, S2G.colores.primary, 40.dp)
            }
        }
        Text(
            when (conexion) {
                EstadoConexion.DESCONECTADO -> "No hay conexión. Toca el indicador de arriba a la derecha para buscar el invernadero."
                EstadoConexion.BUSCANDO -> "Buscando el invernadero…"
                EstadoConexion.CONECTANDO -> "Conectando…"
                EstadoConexion.CONECTADO -> "Esperando los primeros datos…"
            },
            style = S2G.textos.body,
            color = S2G.colores.textMuted,
            textAlign = TextAlign.Center,
        )
    }
}

/* ------------------------------- Resumen ------------------------------- */

/** Tarjeta verde (o roja si hay un problema) con el estado general del invernadero. */
@Composable
private fun TarjetaResumen(d: DatosInvernadero, e: EstadoEsp?) {
    val c = S2G.colores
    val problema = d.errorSensor || d.proteccion
    val (titulo, detalle) = when {
        d.errorSensor -> "Revisa los sensores" to "Error de sensor (BME280, suelo o luz)"
        d.proteccion -> "Protección activa" to "Temperatura alta: ventiladores forzados"
        d.bomba.on -> "Regando" to "La bomba se apaga sola al terminar"
        d.renovacion -> "Renovando el aire" to "Los ventiladores en AUTO están encendidos"
        else -> "Todo en orden" to
            (if (d.modoCultivo) "Modo cultivo activo · dentro del horario de luz" else "Fuera del horario de luz")
    }
    val fondo = if (problema) c.dangerContainer else c.primaryContainer
    val frente = if (problema) c.danger else c.onPrimaryContainer
    val caja = if (problema) c.danger else c.primary

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(fondo).padding(horizontal = 18.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clip(RoundedCornerShape(18.dp)).background(caja).padding(12.dp)) {
                IconoS2G(if (problema) R.drawable.ic_alert else R.drawable.ic_sprout, if (problema) c.dangerContainer else c.onPrimary, 28.dp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("ESTADO DEL INVERNADERO", style = S2G.textos.overline, color = frente)
                Text(titulo, style = S2G.textos.headline, color = frente)
                Text(detalle, style = S2G.textos.caption, color = frente)
            }
        }
        val adafruit = when {
            e == null -> d.mqtt?.let { if (it) "Conectado" else "Desconectado" } ?: "--"
            e.mqtt == "sin_config" -> "Sin configurar"
            e.mqttConectado -> "${e.mqttAck}/${e.mqttPub} ✓"
            else -> "Desconectado"
        }
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniDato("Último riego", if (d.minUltimoRiego == null) "Sin riegos" else minutosATexto(d.minUltimoRiego), Modifier.weight(1f))
            MiniDato("Riegos", "${d.riegos} desde arranque", Modifier.weight(1f))
            MiniDato("Adafruit IO", adafruit, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MiniDato(etiqueta: String, valor: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(S2G.colores.surface).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(etiqueta, style = S2G.textos.caption, color = S2G.colores.textMuted)
        Text(valor, style = S2G.textos.label, color = S2G.colores.text)
    }
}

/* ------------------------------- Mediciones ------------------------------- */

@Composable
private fun Metricas(d: DatosInvernadero, cfg: ConfigEsp?) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TarjetaMetrica(
                "Temperatura", R.drawable.ic_temp, Acento.TEMPERATURA,
                d.temp?.unDecimal() ?: "--", "°C",
                "Ideal 18–27 °C",
                Modifier.weight(1f).fillMaxHeight(),
            )
            TarjetaMetrica(
                "Humedad", R.drawable.ic_drop, Acento.HUMEDAD,
                d.hum?.unDecimal() ?: "--", "%",
                when {
                    d.hum == null && d.temp != null -> "No disponible (BMP280)"
                    cfg != null -> "Extractor desde ${cfg.extOnH.unDecimal()} %"
                    else -> "Humedad del aire"
                },
                Modifier.weight(1f).fillMaxHeight(),
            )
        }
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TarjetaMetrica(
                "Presión", R.drawable.ic_gauge, Acento.PRESION,
                d.pres?.unDecimal() ?: "--", "hPa",
                "Solo vía BLE",
                Modifier.weight(1f).fillMaxHeight(),
            )
            TarjetaMetrica(
                "Luz", R.drawable.ic_sun, Acento.LUZ,
                d.luz?.toString() ?: "--", "%",
                cfg?.let { "Horario ${it.luzInicio}–${it.luzFin}" } ?: "Fotorresistencia",
                Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

/* ------------------------------- Suelo ------------------------------- */

@Composable
private fun TarjetaSuelo(d: DatosInvernadero) {
    val c = S2G.colores
    Tarjeta {
        EncabezadoTarjeta(R.drawable.ic_drop, Acento.SUELO, "Humedad del suelo", "Promedio de los sensores válidos") {
            Insignia("Adafruit IO")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(d.sueloProm?.toString() ?: "--", style = S2G.textos.display, color = c.soil, modifier = Modifier.alignByBaseline())
            Text("%", style = S2G.textos.title, color = c.textMuted, modifier = Modifier.alignByBaseline())
        }
        for (i in 0 until 5) {
            FilaSensor("S${i + 1}", d.suelo.getOrNull(i), d.sensorConectado(i))
        }
        val desconectados = (0 until 5).count { !d.sensorConectado(it) }
        if (desconectados > 0) {
            Text(
                "$desconectados sensor(es) desconectado(s): no entran al promedio.",
                style = S2G.textos.caption,
                color = c.danger,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Insignia("BLE")
            Text(
                "El valor de cada sensor solo se ve en la app.",
                style = S2G.textos.caption,
                color = c.textMuted,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/* ------------------------------- Conectividad ------------------------------- */

@Composable
private fun TarjetaConectividad(d: DatosInvernadero, e: EstadoEsp?) {
    val wifi = when {
        e == null -> d.wifi?.let { if (it) "Conectado" else "Desconectado" } ?: "--"
        e.wifi == "sin_config" -> "Sin configurar"
        e.wifiConectado -> e.ssid + (e.rssi?.let { " · $it dBm" } ?: "")
        else -> "Desconectado"
    }
    val mqtt = when {
        e == null -> d.mqtt?.let { if (it) "Conectado" else "Desconectado" } ?: "--"
        e.mqtt == "sin_config" -> "Sin configurar"
        e.mqttConectado -> (e.aioUser.takeIf { it.isNotEmpty() }?.let { "$it · " } ?: "") + "${e.mqttAck}/${e.mqttPub}"
        else -> "Desconectado"
    }
    val filas = buildList {
        add("Wi‑Fi del ESP32" to wifi)
        if (e != null && e.ip.isNotEmpty()) add("Dirección IP" to e.ip)
        add("Adafruit IO" to mqtt)
        add("Modo cultivo (luz)" to if (d.modoCultivo) "Activo, en horario" else "Fuera del horario")
        add("Último riego" to minutosATexto(d.minUltimoRiego))
        add("Riegos desde el arranque" to d.riegos.toString())
        if (d.renovacion) add("Renovación de aire" to "En curso")
        if (d.proteccion) add("Protección por temperatura" to "ACTIVA")
    }
    Tarjeta(espacio = 0.dp) {
        Box(Modifier.padding(bottom = 6.dp)) {
            EncabezadoTarjeta(R.drawable.ic_wifi, Acento.PRIMARIO, "Conectividad y riego")
        }
        filas.forEachIndexed { i, (etiqueta, valor) ->
            FilaInfo(
                etiqueta,
                valor,
                colorValor = if (etiqueta.startsWith("Protección")) S2G.colores.danger else S2G.colores.text,
                divisor = i < filas.lastIndex,
            )
        }
    }
}
