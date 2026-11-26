package mx.uabc.seed2grow.viewmodel

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mx.uabc.seed2grow.data.Seed2GrowRepository
import mx.uabc.seed2grow.data.model.AccionVentilador
import mx.uabc.seed2grow.data.model.Actuador
import mx.uabc.seed2grow.data.model.ConfigEsp
import mx.uabc.seed2grow.data.model.DatosInvernadero
import mx.uabc.seed2grow.data.model.EstadoConexion
import mx.uabc.seed2grow.data.model.OrdenControl

/**
 * Pantalla de control.
 *
 * La interfaz SIEMPRE muestra el estado real que llega en "datos", nunca el
 * valor que se mandó. Mientras una orden espera su confirmación, el actuador
 * queda "pendiente" (la UI muestra un indicador de carga). Se considera
 * confirmada cuando:
 *  - "datos" ya refleja lo pedido, o
 *  - llega un "datos" al menos [CONFIRMACION_MS] después de la escritura
 *    (el ESP32 ya procesó la orden; si no cambió, es porque la rechazó o
 *    porque una protección lo impide, y se muestra lo real).
 */
class ControlViewModel(private val repo: Seed2GrowRepository) : ViewModel() {

    val datos: StateFlow<DatosInvernadero?> = repo.datos
    val config: StateFlow<ConfigEsp?> = repo.config
    val estadoConexion: StateFlow<EstadoConexion> = repo.estadoConexion

    private data class Pendiente(
        val cumplida: (DatosInvernadero) -> Boolean,
        val confirmarDesde: Long? = null,   // null mientras se escribe (puede tardar si hay que emparejar)
    )

    private val _pendientes = MutableStateFlow<Map<Actuador, Pendiente>>(emptyMap())
    val pendientes: StateFlow<Set<Actuador>> = _pendientes
        .map { it.keys }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    init {
        viewModelScope.launch {
            repo.datosRecibidos.collect { d ->
                val ahora = SystemClock.elapsedRealtime()
                _pendientes.update { mapa ->
                    mapa.filterValues { p ->
                        val desde = p.confirmarDesde ?: return@filterValues true
                        !(p.cumplida(d) || ahora - desde >= CONFIRMACION_MS)
                    }
                }
            }
        }
    }

    /** Inyector o extractor: AUTO / ENCENDIDO / APAGADO. */
    fun ventilador(a: Actuador, accion: AccionVentilador) {
        val cumplida: (DatosInvernadero) -> Boolean = { d ->
            val e = d.actuador(a)
            when (accion) {
                AccionVentilador.AUTO -> !e.esManual
                AccionVentilador.ON -> e.esManual && e.on
                AccionVentilador.OFF -> e.esManual && !e.on
            }
        }
        enviar(OrdenControl(a.clave, accion.clave), listOf(a), cumplida)
    }

    /** Bomba: regar N segundos (el ESP32 la apaga solo al terminar). */
    fun regar(segundos: Int) =
        enviar(OrdenControl(Actuador.BOMBA.clave, "regar", segundos), listOf(Actuador.BOMBA)) { it.bomba.on }

    /** Bomba: detener el riego y dejarla en MANUAL (desactiva el riego automático). */
    fun detenerBomba() =
        enviar(OrdenControl(Actuador.BOMBA.clave, "off"), listOf(Actuador.BOMBA)) { !it.bomba.on && it.bomba.esManual }

    fun bombaAuto() =
        enviar(OrdenControl(Actuador.BOMBA.clave, "auto"), listOf(Actuador.BOMBA)) { !it.bomba.esManual }

    fun todoAutomatico() = enviar(
        OrdenControl(Actuador.TODOS.clave, "auto"),
        listOf(Actuador.BOMBA, Actuador.INYECTOR, Actuador.EXTRACTOR),
    ) { !it.bomba.esManual && !it.inyector.esManual && !it.extractor.esManual }

    private fun enviar(orden: OrdenControl, afectados: List<Actuador>, cumplida: (DatosInvernadero) -> Boolean) {
        if (afectados.any { it in _pendientes.value }) return   // ya hay una orden esperando
        _pendientes.update { it + afectados.associateWith { Pendiente(cumplida) } }

        viewModelScope.launch {
            val ok = repo.enviarOrden(orden)
            if (!ok) {
                quitar(afectados)   // el BleManager ya mostró el motivo
                return@launch
            }
            val ahora = SystemClock.elapsedRealtime()
            _pendientes.update { mapa ->
                mapa.mapValues { (a, p) -> if (a in afectados) p.copy(confirmarDesde = ahora) else p }
            }
            // Si en este tiempo no llegó ningún "datos", se libera el control y se avisa
            delay(TIMEOUT_CONFIRMACION_MS)
            if (afectados.any { it in _pendientes.value }) {
                quitar(afectados)
                repo.mensaje("El invernadero no confirmó la orden; se muestra el último estado conocido.")
            }
        }
    }

    private fun quitar(afectados: List<Actuador>) {
        _pendientes.update { it - afectados.toSet() }
    }

    private companion object {
        const val CONFIRMACION_MS = 2_500L
        const val TIMEOUT_CONFIRMACION_MS = 7_000L
    }
}
