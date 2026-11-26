package mx.uabc.seed2grow.viewmodel

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import mx.uabc.seed2grow.data.Seed2GrowRepository
import mx.uabc.seed2grow.data.model.EstadoConexion

/** Estado global: conexión, Bluetooth y mensajes para el Snackbar. */
class MainViewModel(private val repo: Seed2GrowRepository) : ViewModel() {

    val estadoConexion: StateFlow<EstadoConexion> = repo.estadoConexion
    val bluetoothEncendido: StateFlow<Boolean> = repo.bluetoothEncendido
    val mensajes: SharedFlow<String> = repo.mensajes

    fun hayDispositivoGuardado(): Boolean = repo.dispositivoGuardado() != null

    /** Se conecta solo al último invernadero (si lo hay y no se está conectando ya). */
    fun conectarGuardado() = repo.conectarGuardado()

    fun mensaje(texto: String) = repo.mensaje(texto)
}
