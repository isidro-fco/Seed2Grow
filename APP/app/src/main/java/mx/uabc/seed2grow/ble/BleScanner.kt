package mx.uabc.seed2grow.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import mx.uabc.seed2grow.data.model.DispositivoEncontrado

/**
 * Escaneo BLE filtrado por el nombre "Seed2Grow" o por el UUID del servicio.
 * Los permisos se revisan antes de llegar aquí (pantalla de permisos).
 */
@SuppressLint("MissingPermission")
class BleScanner(
    private val context: Context,
    private val adapterProvider: () -> BluetoothAdapter?,
    private val onError: (String) -> Unit,
) {
    private val _dispositivos = MutableStateFlow<List<DispositivoEncontrado>>(emptyList())
    val dispositivos: StateFlow<List<DispositivoEncontrado>> = _dispositivos.asStateFlow()

    private val _escaneando = MutableStateFlow(false)
    val escaneando: StateFlow<Boolean> = _escaneando.asStateFlow()

    private var callbackManual: ScanCallback? = null
    private val handler = Handler(Looper.getMainLooper())
    private val detenerRunnable = Runnable { detener() }

    private val ajustes: ScanSettings = ScanSettings.Builder()
        .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
        .build()

    /** Dos filtros = "nombre O servicio". */
    private fun filtrosSeed2Grow(): List<ScanFilter> = listOf(
        ScanFilter.Builder().setDeviceName(BleConstants.DEVICE_NAME).build(),
        ScanFilter.Builder().setServiceUuid(ParcelUuid(BleConstants.SERVICE_UUID)).build(),
    )

    /** Inicia la búsqueda manual. Devuelve null si arrancó o un mensaje de error. */
    fun iniciar(duracionMs: Long = DURACION_ESCANEO_MS): String? {
        val adapter = adapterProvider() ?: return "Este teléfono no tiene Bluetooth."
        if (!adapter.isEnabled) return "Bluetooth está apagado. Actívalo para buscar el invernadero."
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && !ubicacionActiva()) {
            return "Activa la ubicación del teléfono: en Android 11 o anterior es necesaria para buscar dispositivos Bluetooth."
        }
        val scanner = adapter.bluetoothLeScanner ?: return "No se pudo usar el escáner Bluetooth."

        detener()
        _dispositivos.value = emptyList()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = agregar(result)
            override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach(::agregar)
            override fun onScanFailed(errorCode: Int) {
                _escaneando.value = false
                callbackManual = null
                onError(mensajeErrorEscaneo(errorCode))
            }
        }
        return try {
            scanner.startScan(filtrosSeed2Grow(), ajustes, cb)
            callbackManual = cb
            _escaneando.value = true
            handler.postDelayed(detenerRunnable, duracionMs)
            null
        } catch (e: SecurityException) {
            "Falta el permiso de Bluetooth para buscar dispositivos."
        }
    }

    fun detener() {
        handler.removeCallbacks(detenerRunnable)
        val cb = callbackManual ?: return
        callbackManual = null
        _escaneando.value = false
        try {
            adapterProvider()?.bluetoothLeScanner?.stopScan(cb)
        } catch (_: Exception) {
            // Bluetooth apagado o sin permiso: el escaneo ya terminó
        }
    }

    private fun agregar(r: ScanResult) {
        val direccion = r.device.address
        val nombre = r.scanRecord?.deviceName
            ?: runCatching { r.device.name }.getOrNull()
            ?: BleConstants.DEVICE_NAME
        val nuevo = DispositivoEncontrado(direccion, nombre, r.rssi)
        val lista = _dispositivos.value.filterNot { it.direccion == direccion } + nuevo
        _dispositivos.value = lista.sortedByDescending { it.rssi }
    }

    /**
     * Busca un dispositivo concreto (para reconectar). Devuelve true si lo
     * encontró antes del timeout.
     */
    suspend fun buscarDireccion(direccion: String, timeoutMs: Long): Boolean {
        val adapter = adapterProvider() ?: return false
        if (!adapter.isEnabled) return false
        val scanner = adapter.bluetoothLeScanner ?: return false
        val encontrado = CompletableDeferred<Boolean>()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                if (result.device.address == direccion) encontrado.complete(true)
            }
            override fun onScanFailed(errorCode: Int) {
                encontrado.complete(false)
            }
        }
        val filtros = listOf(ScanFilter.Builder().setDeviceAddress(direccion).build())
        try {
            scanner.startScan(filtros, ajustes, cb)
        } catch (e: Exception) {
            return false
        }
        return try {
            withTimeoutOrNull(timeoutMs) { encontrado.await() } ?: false
        } finally {
            try {
                scanner.stopScan(cb)
            } catch (_: Exception) {
            }
        }
    }

    private fun ubicacionActiva(): Boolean {
        val lm = context.getSystemService(LocationManager::class.java) ?: return false
        return LocationManagerCompat.isLocationEnabled(lm)
    }

    private fun mensajeErrorEscaneo(codigo: Int): String = when (codigo) {
        ScanCallback.SCAN_FAILED_ALREADY_STARTED -> "Ya hay una búsqueda en curso."
        ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED ->
            "Android no permitió buscar. Apaga y prende el Bluetooth e intenta de nuevo."
        ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED -> "Este teléfono no soporta búsqueda BLE."
        ScanCallback.SCAN_FAILED_INTERNAL_ERROR -> "Error interno del Bluetooth al buscar."
        else -> "No se pudo buscar dispositivos (error $codigo). Espera unos segundos e intenta de nuevo."
    }

    companion object {
        const val DURACION_ESCANEO_MS = 15_000L
    }
}
