package mx.uabc.seed2grow

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import mx.uabc.seed2grow.ui.LocalTema
import mx.uabc.seed2grow.ui.Seed2GrowRoot
import mx.uabc.seed2grow.ui.theme.Seed2GrowTheme
import mx.uabc.seed2grow.ui.theme.temaOscuro

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val temaStore = (application as Seed2GrowApp).tema
        setContent {
            val modo by temaStore.modo.collectAsStateWithLifecycle()
            val oscuro = temaOscuro(modo)
            // Íconos de la barra de estado legibles con el tema elegido (no solo con el del sistema)
            LaunchedEffect(oscuro) {
                val estilo = if (oscuro) SystemBarStyle.dark(Color.TRANSPARENT)
                else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = estilo, navigationBarStyle = estilo)
            }
            CompositionLocalProvider(LocalTema provides temaStore) {
                Seed2GrowTheme(oscuro = oscuro) {
                    Seed2GrowRoot()
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Al salir de verdad (no al girar la pantalla) se cierra el BluetoothGatt
        // para no dejar la conexión colgada.
        if (isFinishing && !isChangingConfigurations) {
            (application as Seed2GrowApp).repositorio.desconectar()
        }
    }
}
