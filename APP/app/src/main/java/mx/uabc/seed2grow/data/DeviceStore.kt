package mx.uabc.seed2grow.data

import android.content.Context

/** Recuerda el último invernadero al que se conectó la app (para reconectar al abrirla). */
class DeviceStore(context: Context) {

    private val prefs = context.getSharedPreferences("seed2grow", Context.MODE_PRIVATE)

    val ultimaDireccion: String?
        get() = prefs.getString(KEY_DIRECCION, null)

    val ultimoNombre: String?
        get() = prefs.getString(KEY_NOMBRE, null)

    fun guardar(direccion: String, nombre: String) {
        prefs.edit()
            .putString(KEY_DIRECCION, direccion)
            .putString(KEY_NOMBRE, nombre)
            .apply()
    }

    fun olvidar() {
        prefs.edit().remove(KEY_DIRECCION).remove(KEY_NOMBRE).apply()
    }

    private companion object {
        const val KEY_DIRECCION = "ultima_direccion"
        const val KEY_NOMBRE = "ultimo_nombre"
    }
}
