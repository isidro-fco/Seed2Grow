package mx.uabc.seed2grow.data

import android.content.Context
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/**
 * Lectura de credenciales Wi-Fi desde un código QR.
 *
 * Formato estándar (el que generan Android, iOS y muchos módems):
 *   WIFI:T:WPA;S:MiRed;P:miContraseña;H:false;;
 * Los campos pueden venir en cualquier orden y los caracteres \ ; , : "
 * se escapan con una barra invertida.
 */
object WifiQr {

    data class Red(
        val ssid: String,
        val pass: String,
        val seguridad: String,          // WPA, WEP, nopass, SAE...
        val advertencia: String? = null,
    )

    /** Abre el escáner de Google (sin permiso de cámara) y devuelve la red leída. */
    fun escanear(context: Context, alLeer: (Red) -> Unit, alFallar: (String) -> Unit) {
        val opciones = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        GmsBarcodeScanning.getClient(context, opciones).startScan()
            .addOnSuccessListener { codigo ->
                val red = codigo.rawValue?.let(::parsear) ?: desdeMlKit(codigo)
                if (red == null) {
                    alFallar("Ese QR no contiene una red Wi-Fi.")
                } else {
                    alLeer(red)
                }
            }
            .addOnFailureListener { e ->
                alFallar(
                    if (e is MlKitException && e.errorCode == MlKitException.UNAVAILABLE) {
                        "El escáner se está descargando de Google Play. Espera unos segundos e inténtalo de nuevo."
                    } else {
                        "No se pudo abrir el escáner de QR: ${e.localizedMessage ?: e.javaClass.simpleName}"
                    },
                )
            }
        // Si el usuario cierra el escáner (addOnCanceledListener) no se muestra nada
    }

    /** Interpreta un texto "WIFI:...;;". Devuelve null si no es un QR de Wi-Fi válido. */
    fun parsear(texto: String): Red? {
        val t = texto.trim()
        if (!t.startsWith("WIFI:", ignoreCase = true)) return null
        val campos = mutableMapOf<String, String>()
        var i = 5
        while (i < t.length) {
            // Clave hasta ':'
            val dosPuntos = t.indexOf(':', i)
            if (dosPuntos < 0) break
            val clave = t.substring(i, dosPuntos).uppercase()
            // Valor hasta ';' sin escapar
            val valor = StringBuilder()
            var j = dosPuntos + 1
            while (j < t.length && t[j] != ';') {
                if (t[j] == '\\' && j + 1 < t.length) j++
                valor.append(t[j])
                j++
            }
            if (clave.isNotEmpty()) campos[clave] = valor.toString()
            i = j + 1
            if (i < t.length && t[i] == ';') break   // ";;" final
        }
        val ssid = campos["S"]?.let(::quitarComillas).orEmpty()
        if (ssid.isEmpty()) return null
        val seguridad = campos["T"].orEmpty().ifEmpty { "nopass" }
        val pass = if (seguridad.equals("nopass", ignoreCase = true)) "" else campos["P"]?.let(::quitarComillas).orEmpty()
        return Red(ssid, pass, seguridad, advertencia(ssid, pass, seguridad))
    }

    private fun desdeMlKit(codigo: Barcode): Red? {
        val w = codigo.wifi ?: return null
        val ssid = w.ssid.orEmpty()
        if (ssid.isEmpty()) return null
        val seguridad = when (w.encryptionType) {
            Barcode.WiFi.TYPE_WEP -> "WEP"
            Barcode.WiFi.TYPE_OPEN -> "nopass"
            else -> "WPA"
        }
        val pass = w.password.orEmpty()
        return Red(ssid, pass, seguridad, advertencia(ssid, pass, seguridad))
    }

    private fun quitarComillas(s: String): String =
        if (s.length >= 2 && s.startsWith('"') && s.endsWith('"')) s.substring(1, s.length - 1) else s

    /** Avisos sobre redes que el ESP32 no puede usar. */
    private fun advertencia(ssid: String, pass: String, seguridad: String): String? = when {
        seguridad.equals("WEP", ignoreCase = true) ->
            "Esta red usa WEP, que el ESP32 no acepta. Cambia el módem a WPA2."
        seguridad.contains("EAP", ignoreCase = true) ->
            "Es una red empresarial (usuario + contraseña); el ESP32 no la soporta."
        ssid.toByteArray().size > 32 -> "El nombre de la red tiene más de 32 caracteres."
        pass.isNotEmpty() && (pass.length < 8 || pass.length > 64) ->
            "La contraseña debe tener de 8 a 64 caracteres."
        else -> null
    }
}
