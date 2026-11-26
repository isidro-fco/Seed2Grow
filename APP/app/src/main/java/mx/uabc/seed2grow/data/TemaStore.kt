package mx.uabc.seed2grow.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import mx.uabc.seed2grow.ui.theme.ModoTema

/** Guarda el tema elegido en Ajustes → Apariencia (Claro, Oscuro o Sistema). */
class TemaStore(context: Context) {

    private val prefs = context.getSharedPreferences("seed2grow", Context.MODE_PRIVATE)

    private val _modo = MutableStateFlow(
        ModoTema.entries.firstOrNull { it.clave == prefs.getString(KEY_TEMA, null) } ?: ModoTema.SISTEMA,
    )
    val modo: StateFlow<ModoTema> = _modo.asStateFlow()

    fun cambiar(nuevo: ModoTema) {
        _modo.value = nuevo
        prefs.edit().putString(KEY_TEMA, nuevo.clave).apply()
    }

    private companion object {
        const val KEY_TEMA = "tema"
    }
}
