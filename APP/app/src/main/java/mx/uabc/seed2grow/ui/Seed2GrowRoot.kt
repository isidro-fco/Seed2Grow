package mx.uabc.seed2grow.ui

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import mx.uabc.seed2grow.R
import mx.uabc.seed2grow.ble.PermisosBle
import mx.uabc.seed2grow.data.TemaStore
import mx.uabc.seed2grow.ui.components.BarraNavegacion
import mx.uabc.seed2grow.ui.components.BarraSuperior
import mx.uabc.seed2grow.ui.components.Boton
import mx.uabc.seed2grow.ui.components.ChipConexion
import mx.uabc.seed2grow.ui.components.ItemNavegacion
import mx.uabc.seed2grow.ui.components.Nota
import mx.uabc.seed2grow.ui.components.TipoBoton
import mx.uabc.seed2grow.ui.components.Acento
import mx.uabc.seed2grow.ui.screens.AcercaScreen
import mx.uabc.seed2grow.ui.screens.ConexionScreen
import mx.uabc.seed2grow.ui.screens.ConfigScreen
import mx.uabc.seed2grow.ui.screens.ControlScreen
import mx.uabc.seed2grow.ui.screens.PanelScreen
import mx.uabc.seed2grow.ui.screens.PermisosScreen
import mx.uabc.seed2grow.ui.theme.S2G
import mx.uabc.seed2grow.viewmodel.AppViewModelProvider
import mx.uabc.seed2grow.viewmodel.MainViewModel

/** Rutas de navegación. */
object Rutas {
    const val CONEXION = "conexion"
    const val PANEL = "panel"
    const val CONTROL = "control"
    const val CONFIG = "config"
    const val ACERCA = "acerca"
}

/** Preferencia de tema (Ajustes → Apariencia). La provee MainActivity. */
val LocalTema = staticCompositionLocalOf<TemaStore> { error("TemaStore no provisto") }

private val pestanas = listOf(
    ItemNavegacion(Rutas.PANEL, "Panel", R.drawable.ic_home),
    ItemNavegacion(Rutas.CONTROL, "Control", R.drawable.ic_sliders),
    ItemNavegacion(Rutas.CONFIG, "Ajustes", R.drawable.ic_settings),
    ItemNavegacion(Rutas.ACERCA, "Acerca de", R.drawable.ic_info),
)

/** Raíz: primero los permisos, después la app. */
@Composable
fun Seed2GrowRoot() {
    val context = LocalContext.current
    var permisosOk by remember { mutableStateOf(PermisosBle.concedidos(context)) }
    // Por si el usuario los concede desde Ajustes y regresa
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        permisosOk = PermisosBle.concedidos(context)
    }
    if (permisosOk) {
        AppPrincipal()
    } else {
        PermisosScreen(onConcedidos = { permisosOk = true })
    }
}

@Composable
private fun AppPrincipal(vm: MainViewModel = viewModel(factory = AppViewModelProvider.Factory)) {
    val navController = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val conexion by vm.estadoConexion.collectAsStateWithLifecycle()
    val bluetoothOn by vm.bluetoothEncendido.collectAsStateWithLifecycle()

    // Pedir que se active el Bluetooth
    val activarBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode != Activity.RESULT_OK) {
            vm.mensaje("Bluetooth sigue apagado: la app no puede conectarse al invernadero.")
        }
    }
    val pedirBluetooth = {
        try {
            activarBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } catch (e: SecurityException) {
            vm.mensaje("Falta el permiso de Bluetooth.")
        }
    }
    var yaSePidio by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(bluetoothOn) {
        if (!bluetoothOn && !yaSePidio) {
            yaSePidio = true
            pedirBluetooth()
        }
    }

    // Mensajes del BleManager y de los ViewModels -> Snackbar
    LaunchedEffect(Unit) {
        vm.mensajes.collect { snackbar.showSnackbar(it, withDismissAction = true) }
    }

    // Conectarse solo al último dispositivo al abrir la app
    LaunchedEffect(Unit) { vm.conectarGuardado() }

    val inicio = rememberSaveable { if (vm.hayDispositivoGuardado()) Rutas.PANEL else Rutas.CONEXION }
    val rutaActual = navController.currentBackStackEntryAsState().value?.destination?.route
    val titulo = when (rutaActual) {
        Rutas.CONEXION -> "Conexión"
        Rutas.CONTROL -> "Control"
        Rutas.CONFIG -> "Ajustes"
        Rutas.ACERCA -> "Acerca de"
        else -> "Panel"
    }
    val supertitulo = when (rutaActual) {
        Rutas.CONEXION -> "Bluetooth"
        Rutas.CONTROL -> "Actuadores"
        Rutas.CONFIG -> "Configuración"
        else -> "Seed2Grow"
    }
    val enConexion = rutaActual == Rutas.CONEXION

    Scaffold(
        containerColor = S2G.colores.bg,
        contentWindowInsets = WindowInsets(0.dp),
        topBar = {
            BarraSuperior(
                supertitulo = supertitulo,
                titulo = titulo,
                onRegresar = if (enConexion) {
                    { if (!navController.popBackStack()) navegar(navController, Rutas.PANEL) }
                } else {
                    null
                },
                derecha = {
                    ChipConexion(conexion, onClick = { if (!enConexion) navegar(navController, Rutas.CONEXION) })
                },
            )
        },
        bottomBar = {
            // Conexión no es una pestaña: se resalta Panel, como en el diseño
            BarraNavegacion(pestanas, if (enConexion) Rutas.PANEL else rutaActual, onSeleccion = { navegar(navController, it) })
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (!bluetoothOn) {
                Nota(
                    titulo = "Bluetooth apagado",
                    texto = "Actívalo para conectar con el invernadero.",
                    icono = R.drawable.ic_bt,
                    acento = Acento.PELIGRO,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    accion = {
                        Boton("Activar Bluetooth", onClick = pedirBluetooth, tipo = TipoBoton.PELIGRO, compacto = true)
                    },
                )
            }
            NavHost(navController = navController, startDestination = inicio, modifier = Modifier.weight(1f)) {
                composable(Rutas.CONEXION) {
                    ConexionScreen(onConectar = { navegar(navController, Rutas.PANEL) })
                }
                composable(Rutas.PANEL) { PanelScreen() }
                composable(Rutas.CONTROL) { ControlScreen() }
                composable(Rutas.CONFIG) { ConfigScreen() }
                composable(Rutas.ACERCA) { AcercaScreen() }
            }
        }
    }
}

private fun navegar(nav: NavHostController, ruta: String) {
    nav.navigate(ruta) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
