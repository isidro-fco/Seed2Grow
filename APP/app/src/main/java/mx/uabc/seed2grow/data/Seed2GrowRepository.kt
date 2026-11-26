package mx.uabc.seed2grow.data

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import mx.uabc.seed2grow.ble.BleManager
import mx.uabc.seed2grow.data.model.ConfigEsp
import mx.uabc.seed2grow.data.model.DatosInvernadero
import mx.uabc.seed2grow.data.model.DispositivoEncontrado
import mx.uabc.seed2grow.data.model.EstadoConexion
import mx.uabc.seed2grow.data.model.EstadoEsp
import mx.uabc.seed2grow.data.model.Muestra
import mx.uabc.seed2grow.data.model.OrdenControl

/**
 * Repositorio: única puerta de los ViewModels hacia el invernadero.
 * El BleManager es la fuente de verdad; aquí además se guarda en memoria el
 * historial de los últimos 10 minutos para la gráfica del panel.
 */
class Seed2GrowRepository(
    val ble: BleManager,
    scope: CoroutineScope,
) {
    val estadoConexion: StateFlow<EstadoConexion> = ble.estadoConexion
    val bluetoothEncendido: StateFlow<Boolean> = ble.bluetoothEncendido
    val datos: StateFlow<DatosInvernadero?> = ble.datos
    val datosRecibidos: SharedFlow<DatosInvernadero> = ble.datosRecibidos
    val estado: StateFlow<EstadoEsp?> = ble.estado
    val config: StateFlow<ConfigEsp?> = ble.config
    val mensajes: SharedFlow<String> = ble.mensajes
    val nombreDispositivo: StateFlow<String?> = ble.nombreDispositivo
    val dispositivos: StateFlow<List<DispositivoEncontrado>> = ble.scanner.dispositivos
    val escaneando: StateFlow<Boolean> = ble.scanner.escaneando

    private val _historial = MutableStateFlow<List<Muestra>>(emptyList())
    val historial: StateFlow<List<Muestra>> = _historial.asStateFlow()

    init {
        // Cada "datos" recibido se agrega al historial; se descarta lo más viejo que 10 min
        scope.launch {
            ble.datosRecibidos.collect { d ->
                val ahora = SystemClock.elapsedRealtime()
                val muestra = Muestra(ahora, d.temp, d.hum, d.sueloProm)
                _historial.update { lista ->
                    (lista + muestra).filter { ahora - it.tiempoMs <= VENTANA_HISTORIAL_MS }
                }
            }
        }
    }

    /* ---------------- Conexión ---------------- */

    fun buscar(): String? = ble.scanner.iniciar()
    fun detenerBusqueda() = ble.scanner.detener()
    fun conectar(direccion: String, nombre: String) = ble.conectar(direccion, nombre)
    fun conectarGuardado() = ble.conectarGuardado()
    fun desconectar() = ble.desconectar()
    fun olvidarDispositivo() = ble.olvidarDispositivo()
    fun dispositivoGuardado(): String? = ble.dispositivoGuardado()

    /* ---------------- Órdenes ---------------- */

    suspend fun enviarOrden(orden: OrdenControl): Boolean = ble.enviarOrden(orden)
    suspend fun enviarWifi(ssid: String, pass: String): Boolean = ble.enviarWifi(ssid, pass)
    suspend fun enviarAdafruit(user: String, key: String): Boolean = ble.enviarAdafruit(user, key)
    suspend fun enviarConfig(json: JsonObject): Boolean = ble.enviarConfig(json.toString())
    suspend fun enviarComando(comando: String): Boolean = ble.enviarComando(comando)
    suspend fun leerConfig(): Boolean = ble.leerConfig()

    fun mensaje(texto: String) = ble.mensaje(texto)

    companion object {
        const val VENTANA_HISTORIAL_MS = 10 * 60 * 1000L
    }
}
