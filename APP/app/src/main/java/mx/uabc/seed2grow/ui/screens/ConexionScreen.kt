package mx.uabc.seed2grow.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import mx.uabc.seed2grow.R
import mx.uabc.seed2grow.data.model.DispositivoEncontrado
import mx.uabc.seed2grow.data.model.EstadoConexion
import mx.uabc.seed2grow.ui.calidadSenal
import mx.uabc.seed2grow.ui.components.Acento
import mx.uabc.seed2grow.ui.components.BarrasSenal
import mx.uabc.seed2grow.ui.components.Boton
import mx.uabc.seed2grow.ui.components.CajaIcono
import mx.uabc.seed2grow.ui.components.IconoS2G
import mx.uabc.seed2grow.ui.components.Insignia
import mx.uabc.seed2grow.ui.components.Nota
import mx.uabc.seed2grow.ui.components.Tarjeta
import mx.uabc.seed2grow.ui.components.TipoBoton
import mx.uabc.seed2grow.ui.components.TituloSeccion
import mx.uabc.seed2grow.ui.theme.S2G
import mx.uabc.seed2grow.viewmodel.AppViewModelProvider
import mx.uabc.seed2grow.viewmodel.ConexionViewModel

/** Buscar el invernadero, ver la señal y conectarse. */
@Composable
fun ConexionScreen(
    onConectar: () -> Unit,
    vm: ConexionViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val dispositivos by vm.dispositivos.collectAsStateWithLifecycle()
    val escaneando by vm.escaneando.collectAsStateWithLifecycle()
    val conexion by vm.estadoConexion.collectAsStateWithLifecycle()
    val nombre by vm.nombreDispositivo.collectAsStateWithLifecycle()
    val direccion = remember(nombre) { vm.direccionGuardada() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            TarjetaActual(
                nombre = nombre,
                direccion = direccion,
                conexion = conexion,
                rssi = dispositivos.firstOrNull { it.direccion == direccion }?.rssi,
                onReconectar = vm::reconectar,
                onDesconectar = vm::desconectar,
                onOlvidar = vm::olvidar,
            )
        }

        item {
            Boton(
                if (escaneando) "Buscando… (toca para detener)" else "Buscar invernaderos",
                onClick = { if (escaneando) vm.detenerBusqueda() else vm.buscar() },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item {
            TituloSeccion("Invernaderos cercanos") {
                if (dispositivos.isNotEmpty()) {
                    Insignia(if (dispositivos.size == 1) "1 encontrado" else "${dispositivos.size} encontrados")
                }
            }
        }

        if (dispositivos.isEmpty()) {
            item {
                Text(
                    if (escaneando) "Buscando dispositivos \"Seed2Grow\" cerca…"
                    else "Toca \"Buscar invernaderos\" para ver los que están cerca.",
                    style = S2G.textos.body,
                    color = S2G.colores.textMuted,
                )
            }
        }

        items(dispositivos, key = { it.direccion }) { d ->
            FilaDispositivo(d, onConectar = {
                vm.conectar(d)
                onConectar()
            })
        }

        item {
            Nota(
                titulo = "¿No aparece tu invernadero?",
                texto = "Verifica que el ESP32 esté encendido y a menos de 10 m. El Bluetooth del teléfono debe estar activo.",
                icono = R.drawable.ic_radar,
                acento = Acento.NEUTRO,
            )
        }
    }
}

@Composable
private fun TarjetaActual(
    nombre: String?,
    direccion: String?,
    conexion: EstadoConexion,
    rssi: Int?,
    onReconectar: () -> Unit,
    onDesconectar: () -> Unit,
    onOlvidar: () -> Unit,
) {
    val c = S2G.colores
    Tarjeta(espacio = 16.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clip(RoundedCornerShape(18.dp)).background(if (nombre != null) c.primary else c.surface2).padding(12.dp)) {
                IconoS2G(R.drawable.ic_sprout, if (nombre != null) c.onPrimary else c.textMuted, 26.dp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("INVERNADERO ACTUAL", style = S2G.textos.overline, color = c.textMuted)
                Text(nombre ?: "Ninguno todavía", style = S2G.textos.title, color = c.text)
                if (direccion != null) Text(direccion, style = S2G.textos.mono, color = c.textMuted)
            }
        }
        if (nombre == null) {
            Text(
                "Todavía no te has conectado a ningún invernadero. Búscalo abajo.",
                style = S2G.textos.caption,
                color = c.textMuted,
            )
            return@Tarjeta
        }

        // Estado de la conexión (con la señal si el escaneo la conoce)
        val conectado = conexion == EstadoConexion.CONECTADO
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(if (conectado) c.primaryContainer else c.surface2)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (rssi != null) BarrasSenal(rssi)
            Text(
                when {
                    // Conectado y con señal conocida: solo la señal, como en el diseño
                    conectado && rssi != null -> "Señal ${calidadSenal(rssi).lowercase()} · $rssi dBm"
                    rssi != null -> "${conexion.etiqueta} · Señal ${calidadSenal(rssi).lowercase()} · $rssi dBm"
                    else -> conexion.etiqueta
                },
                style = S2G.textos.label,
                color = if (conectado) c.onPrimaryContainer else c.textMuted,
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (conexion == EstadoConexion.DESCONECTADO) {
                Boton("Reconectar", onClick = onReconectar, modifier = Modifier.weight(1f))
            } else {
                Boton("Desconectar", onClick = onDesconectar, tipo = TipoBoton.CONTORNO, modifier = Modifier.weight(1f))
            }
            Boton("Olvidar", onClick = onOlvidar, tipo = TipoBoton.PELIGRO, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun FilaDispositivo(d: DispositivoEncontrado, onConectar: () -> Unit) {
    Tarjeta(relleno = PaddingValues(horizontal = 18.dp, vertical = 14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CajaIcono(R.drawable.ic_bt, Acento.HUMEDAD, relleno = 10.dp, radio = 14.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(d.nombre, style = S2G.textos.bodyStrong, color = S2G.colores.text)
                Text(d.direccion, style = S2G.textos.mono, color = S2G.colores.textMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    BarrasSenal(d.rssi)
                    Text("${d.rssi} dBm · ${calidadSenal(d.rssi)}", style = S2G.textos.caption, color = S2G.colores.textMuted)
                }
            }
            Boton("Conectar", onClick = onConectar, tipo = TipoBoton.TONAL, compacto = true)
        }
    }
}
