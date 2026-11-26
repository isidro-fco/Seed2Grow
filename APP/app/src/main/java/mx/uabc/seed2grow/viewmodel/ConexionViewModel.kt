package mx.uabc.seed2grow.viewmodel

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.StateFlow
import mx.uabc.seed2grow.data.Seed2GrowRepository
import mx.uabc.seed2grow.data.model.DispositivoEncontrado
import mx.uabc.seed2grow.data.model.EstadoConexion

/** Pantalla de conexión: búsqueda, lista de dispositivos y conectar/desconectar. */
class ConexionViewModel(private val repo: Seed2GrowRepository) : ViewModel() {

    val dispositivos: StateFlow<List<DispositivoEncontrado>> = repo.dispositivos
    val escaneando: StateFlow<Boolean> = repo.escaneando
    val estadoConexion: StateFlow<EstadoConexion> = repo.estadoConexion
    val nombreDispositivo: StateFlow<String?> = repo.nombreDispositivo

    fun buscar() {
        repo.buscar()?.let(repo::mensaje)
    }

    fun detenerBusqueda() = repo.detenerBusqueda()

    fun conectar(d: DispositivoEncontrado) = repo.conectar(d.direccion, d.nombre)

    fun desconectar() = repo.desconectar()

    fun olvidar() = repo.olvidarDispositivo()

    fun hayDispositivoGuardado(): Boolean = repo.dispositivoGuardado() != null

    /** Dirección MAC del invernadero guardado (o null). */
    fun direccionGuardada(): String? = repo.dispositivoGuardado()

    fun reconectar() = repo.conectarGuardado()

    override fun onCleared() {
        repo.detenerBusqueda()
    }
}
