package mx.uabc.seed2grow.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import mx.uabc.seed2grow.BuildConfig
import mx.uabc.seed2grow.R
import mx.uabc.seed2grow.ui.components.Acento
import mx.uabc.seed2grow.ui.components.CajaIcono
import mx.uabc.seed2grow.ui.components.EncabezadoTarjeta
import mx.uabc.seed2grow.ui.components.FilaInfo
import mx.uabc.seed2grow.ui.components.IconoS2G
import mx.uabc.seed2grow.ui.components.Tarjeta
import mx.uabc.seed2grow.ui.components.coloresAcento
import mx.uabc.seed2grow.ui.theme.S2G
import mx.uabc.seed2grow.viewmodel.AppViewModelProvider
import mx.uabc.seed2grow.viewmodel.PanelViewModel

/** Integrantes del equipo (iniciales y color del avatar). */
private val INTEGRANTES = listOf(
    Triple("Isidro Francisco Pérez Paz", "IP", Acento.PRIMARIO),
    Triple("Ángel Rey Rodríguez", "ÁR", Acento.HUMEDAD),
    Triple("Héctor Alfredo Vásquez Carpio", "HV", Acento.TEMPERATURA),
)

@Composable
fun AcercaScreen(vm: PanelViewModel = viewModel(factory = AppViewModelProvider.Factory)) {
    val estado by vm.estado.collectAsStateWithLifecycle()
    val fw = estado?.fw?.takeIf { it.isNotEmpty() }
    val c = S2G.colores

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Portada
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(c.primaryContainer)
                .padding(horizontal = 18.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.clip(RoundedCornerShape(26.dp)).background(c.primary).padding(18.dp)) {
                IconoS2G(R.drawable.ic_sprout, c.onPrimary, 40.dp)
            }
            Text("Seed2Grow", style = S2G.textos.display, color = c.onPrimaryContainer)
            Text("Mini invernadero inteligente IoT", style = S2G.textos.body, color = c.onPrimaryContainer, textAlign = TextAlign.Center)
        }

        // Versiones
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TarjetaVersion("App", R.drawable.ic_phone, Acento.PRIMARIO, BuildConfig.VERSION_NAME, Modifier.weight(1f))
            TarjetaVersion("Firmware ESP32", R.drawable.ic_cpu, Acento.PRESION, fw, Modifier.weight(1f))
        }

        Tarjeta(espacio = 0.dp) {
            Box(Modifier.padding(bottom = 6.dp)) {
                EncabezadoTarjeta(R.drawable.ic_book, Acento.HUMEDAD, "Proyecto")
            }
            FilaInfo("Materia", "Internet de las Cosas")
            FilaInfo("Universidad", "UABC")
            FilaInfo("Facultad", "FIAD · Ingeniería, Arquitectura y Diseño")
            FilaInfo("Grupo", "961", divisor = false)
        }

        Tarjeta {
            EncabezadoTarjeta(R.drawable.ic_users, Acento.TEMPERATURA, "Integrantes")
            INTEGRANTES.forEach { (nombre, iniciales, acento) ->
                val (color, fondo) = coloresAcento(acento)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(fondo), contentAlignment = Alignment.Center) {
                        Text(iniciales, style = S2G.textos.label, color = color)
                    }
                    Text(nombre, style = S2G.textos.bodyStrong, color = c.text, modifier = Modifier.weight(1f))
                }
            }
        }

        Text(
            "Hecho en Ensenada, B.C. · 2026",
            style = S2G.textos.caption,
            color = c.textSubtle,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
    }
}

@Composable
private fun TarjetaVersion(titulo: String, @DrawableRes icono: Int, acento: Acento, version: String?, modifier: Modifier) {
    Tarjeta(modifier.fillMaxHeight(), relleno = PaddingValues(16.dp), espacio = 10.dp) {
        CajaIcono(icono, acento)
        Text(titulo, style = S2G.textos.caption, color = S2G.colores.textMuted)
        if (version != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("v", style = S2G.textos.bodyStrong, color = S2G.colores.textMuted, modifier = Modifier.alignByBaseline())
                Text(version, style = S2G.textos.value, color = S2G.colores.text, modifier = Modifier.alignByBaseline())
            }
        } else {
            Text("Conecta el invernadero para verla", style = S2G.textos.caption, color = S2G.colores.textSubtle)
        }
    }
}
