package mx.uabc.seed2grow.ble

import android.bluetooth.BluetoothGatt
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Resultado de una operación GATT (estado del callback y, en lecturas, el valor). */
class GattResult(val status: Int, val value: ByteArray? = null) {

    val exito: Boolean get() = status == BluetoothGatt.GATT_SUCCESS

    /** Errores que significan "hay que emparejar / cifrar el enlace". */
    val esErrorDeSeguridad: Boolean
        get() = status == GATT_INSUFFICIENT_AUTHENTICATION ||
            status == GATT_INSUFFICIENT_ENCRYPTION ||
            status == GATT_AUTH_FAIL

    fun describir(): String = when (status) {
        BluetoothGatt.GATT_SUCCESS -> "correcto"
        STATUS_TIMEOUT -> "el invernadero no respondió a tiempo"
        STATUS_NO_INICIADA -> "Android no aceptó la operación"
        STATUS_DESCONECTADO -> "se perdió la conexión"
        STATUS_SIN_CARACTERISTICA -> "el invernadero no tiene esa característica"
        GATT_INSUFFICIENT_AUTHENTICATION, GATT_AUTH_FAIL -> "falta emparejar el teléfono"
        GATT_INSUFFICIENT_ENCRYPTION -> "el enlace no está cifrado"
        else -> "código $status"
    }

    companion object {
        const val STATUS_TIMEOUT = -100
        const val STATUS_NO_INICIADA = -101
        const val STATUS_DESCONECTADO = -102
        const val STATUS_SIN_CARACTERISTICA = -103

        const val GATT_INSUFFICIENT_AUTHENTICATION = 5
        const val GATT_INSUFFICIENT_ENCRYPTION = 15
        const val GATT_AUTH_FAIL = 137   // 0x89, lo reportan varios teléfonos
    }
}

/**
 * Cola de operaciones GATT.
 *
 * Android NO permite dos operaciones GATT al mismo tiempo: si se lanza una
 * lectura mientras otra escritura espera su callback, la segunda falla en
 * silencio. Esta cola ejecuta UNA operación a la vez (lectura, escritura,
 * descriptor o MTU), espera su callback y tiene timeout.
 *
 * Uso: el BleManager llama a [ejecutar] y, desde el BluetoothGattCallback,
 * llama a [completar] con el resultado.
 */
class GattOperationQueue {

    private val mutex = Mutex()

    @Volatile
    private var pendiente: CompletableDeferred<GattResult>? = null

    /**
     * Ejecuta una operación. [iniciar] debe lanzar la operación en el
     * BluetoothGatt y devolver true si Android la aceptó.
     */
    suspend fun ejecutar(
        nombre: String,
        timeoutMs: Long = TIMEOUT_MS,
        iniciar: () -> Boolean,
    ): GattResult = mutex.withLock {
        for (intento in 1..MAX_INTENTOS_INICIO) {
            val deferred = CompletableDeferred<GattResult>()
            pendiente = deferred
            val aceptada = try {
                iniciar()
            } catch (e: SecurityException) {
                Log.w(TAG, "$nombre: falta permiso de Bluetooth", e)
                false
            }
            if (aceptada) {
                val r = withTimeoutOrNull(timeoutMs) { deferred.await() }
                    ?: GattResult(GattResult.STATUS_TIMEOUT)
                pendiente = null
                if (!r.exito) Log.w(TAG, "$nombre: ${r.describir()}")
                return@withLock r
            }
            // Android puede rechazarla si todavía está ocupado: se reintenta un poco después
            pendiente = null
            delay(RETARDO_REINTENTO_MS * intento)
        }
        Log.w(TAG, "$nombre: Android no aceptó la operación")
        GattResult(GattResult.STATUS_NO_INICIADA)
    }

    /** Lo llama el callback GATT cuando termina la operación en curso. */
    fun completar(resultado: GattResult) {
        pendiente?.complete(resultado)
    }

    /** Cancela la operación en curso (por ejemplo, al desconectarse). */
    fun cancelar(status: Int = GattResult.STATUS_DESCONECTADO) {
        pendiente?.complete(GattResult(status))
    }

    private companion object {
        const val TAG = "GattQueue"
        const val TIMEOUT_MS = 6_000L
        const val MAX_INTENTOS_INICIO = 3
        const val RETARDO_REINTENTO_MS = 100L
    }
}
