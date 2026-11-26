package mx.uabc.seed2grow.ble

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Permisos que hay que pedir en tiempo de ejecución.
 * - Android 12+: BLUETOOTH_SCAN (neverForLocation) y BLUETOOTH_CONNECT.
 * - Android 11 o inferior: ACCESS_FINE_LOCATION (BLUETOOTH y BLUETOOTH_ADMIN
 *   se conceden al instalar, solo van en el manifest).
 */
object PermisosBle {

    val requeridos: Array<String>
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun concedidos(context: Context): Boolean = requeridos.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    /** Texto que explica para qué se usa cada permiso. */
    val explicacion: String
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            "• Dispositivos cercanos (buscar): para encontrar el invernadero Seed2Grow por Bluetooth. " +
                "No se usa para saber tu ubicación.\n" +
                "• Dispositivos cercanos (conectar): para conectarse al ESP32, recibir las lecturas y mandar órdenes."
        } else {
            "• Ubicación: en Android 11 o anterior el sistema la exige para buscar dispositivos Bluetooth. " +
                "La app no lee ni guarda tu ubicación.\n" +
                "• Bluetooth: para conectarse al ESP32, recibir las lecturas y mandar órdenes."
        }
}
