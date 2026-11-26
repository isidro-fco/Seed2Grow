package mx.uabc.seed2grow.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import mx.uabc.seed2grow.R
import mx.uabc.seed2grow.ble.PermisosBle
import mx.uabc.seed2grow.ui.components.Acento
import mx.uabc.seed2grow.ui.components.Aviso
import mx.uabc.seed2grow.ui.components.Boton
import mx.uabc.seed2grow.ui.components.EncabezadoTarjeta
import mx.uabc.seed2grow.ui.components.IconoS2G
import mx.uabc.seed2grow.ui.components.Tarjeta
import mx.uabc.seed2grow.ui.components.TipoBoton
import mx.uabc.seed2grow.ui.theme.S2G

/** Explica para qué se usan los permisos y los pide. */
@Composable
fun PermisosScreen(onConcedidos: () -> Unit) {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val corrutinas = rememberCoroutineScope()
    var negado by remember { mutableStateOf(false) }

    val pedir = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.all { it }) {
            onConcedidos()
        } else {
            negado = true
            corrutinas.launch {
                snackbar.showSnackbar("Permisos negados: sin ellos la app no puede encontrar ni controlar el invernadero.")
            }
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = S2G.colores.bg) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(S2G.colores.primaryContainer)
                    .padding(horizontal = 18.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.clip(RoundedCornerShape(26.dp)).background(S2G.colores.primary).padding(18.dp)) {
                    IconoS2G(R.drawable.ic_sprout, S2G.colores.onPrimary, 40.dp)
                }
                Text("Bienvenido a Seed2Grow", style = S2G.textos.headline, color = S2G.colores.onPrimaryContainer, textAlign = TextAlign.Center)
                Text(
                    "La app se conecta por Bluetooth Low Energy al ESP32 de tu invernadero para mostrar las " +
                        "lecturas en tiempo real, controlar la bomba y los ventiladores y cambiar la configuración.",
                    style = S2G.textos.body,
                    color = S2G.colores.onPrimaryContainer,
                    textAlign = TextAlign.Center,
                )
            }
            Tarjeta {
                EncabezadoTarjeta(R.drawable.ic_bt, Acento.HUMEDAD, "Permisos que se necesitan")
                Text(PermisosBle.explicacion, style = S2G.textos.body, color = S2G.colores.textMuted)
            }
            Boton("Dar permisos", onClick = { pedir.launch(PermisosBle.requeridos) }, modifier = Modifier.fillMaxWidth())
            if (negado) {
                Aviso("Si Android ya no muestra el diálogo, concede los permisos desde los ajustes de la app.")
                Boton(
                    "Abrir ajustes de la app",
                    onClick = {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                    },
                    tipo = TipoBoton.CONTORNO,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
