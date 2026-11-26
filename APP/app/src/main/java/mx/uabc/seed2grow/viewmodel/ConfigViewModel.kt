package mx.uabc.seed2grow.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mx.uabc.seed2grow.data.CampoConfig
import mx.uabc.seed2grow.data.Seed2GrowRepository
import mx.uabc.seed2grow.data.model.ConfigEsp
import mx.uabc.seed2grow.data.model.EstadoConexion
import mx.uabc.seed2grow.data.model.EstadoEsp
import mx.uabc.seed2grow.data.validarConfig

/** Pantalla de configuración: Wi-Fi, Adafruit IO, umbrales, calibración y reinicio. */
class ConfigViewModel(private val repo: Seed2GrowRepository) : ViewModel() {

    val config: StateFlow<ConfigEsp?> = repo.config
    val estado: StateFlow<EstadoEsp?> = repo.estado
    val estadoConexion: StateFlow<EstadoConexion> = repo.estadoConexion

    /* ---------------- Formulario de umbrales y tiempos ---------------- */

    private val _valores = MutableStateFlow<Map<CampoConfig, String>>(emptyMap())
    val valores: StateFlow<Map<CampoConfig, String>> = _valores.asStateFlow()

    private val _renovOn = MutableStateFlow(true)
    val renovOn: StateFlow<Boolean> = _renovOn.asStateFlow()

    private val _errores = MutableStateFlow<Map<CampoConfig, String>>(emptyMap())
    val errores: StateFlow<Map<CampoConfig, String>> = _errores.asStateFlow()

    private val _ocupado = MutableStateFlow(false)
    /** true mientras se envía algo (para deshabilitar botones y mostrar carga). */
    val ocupado: StateFlow<Boolean> = _ocupado.asStateFlow()

    private val _editado = MutableStateFlow(false)
    val editado: StateFlow<Boolean> = _editado.asStateFlow()

    init {
        // Cuando llega (o cambia) la config del ESP32 se llena el formulario,
        // salvo que el usuario esté editando.
        viewModelScope.launch {
            repo.config.filterNotNull().collect { c -> if (!_editado.value) cargarDesde(c) }
        }
    }

    private fun cargarDesde(c: ConfigEsp) {
        _valores.value = CampoConfig.entries.associateWith { it.leer(c) }
        _renovOn.value = c.renovOn
        _errores.value = emptyMap()
    }

    fun cambiar(campo: CampoConfig, valor: String) {
        _editado.value = true
        _valores.update { it + (campo to valor) }
        _errores.update { it - campo }
    }

    fun cambiarRenovacion(activa: Boolean) {
        _editado.value = true
        _renovOn.value = activa
    }

    /** Descarta los cambios y vuelve a los valores del ESP32. */
    fun descartarCambios() {
        _editado.value = false
        repo.config.value?.let(::cargarDesde)
    }

    fun guardarConfig() {
        val r = validarConfig(_valores.value, _renovOn.value)
        _errores.value = r.errores
        val json = r.json
        if (json == null) {
            repo.mensaje(r.errorGeneral ?: "Revisa los datos.")
            return
        }
        trabajo {
            if (repo.enviarConfig(json)) {
                _editado.value = false
                delay(800)
                repo.leerConfig()   // muestra lo que realmente quedó guardado
            }
        }
    }

    fun releerConfig() = trabajo {
        _editado.value = false
        repo.leerConfig()
    }

    /* ---------------- Wi-Fi y Adafruit IO ---------------- */

    /** Devuelve un error de validación o null si se mandó. [alTerminar] se llama si el envío fue correcto. */
    fun guardarWifi(ssid: String, pass: String, alTerminar: () -> Unit): String? {
        val s = ssid.trim()
        if (s.isEmpty() || s.toByteArray().size > 32) return "El nombre de la red debe tener de 1 a 32 caracteres."
        if (pass.isNotEmpty() && pass.length !in 8..64) return "La contraseña debe estar vacía (red abierta) o tener de 8 a 64 caracteres."
        trabajo { if (repo.enviarWifi(s, pass)) alTerminar() }
        return null
    }

    fun guardarAdafruit(user: String, key: String, alTerminar: () -> Unit): String? {
        val u = user.trim()
        val k = key.trim()
        if (u.isEmpty() || u.length > 63) return "El usuario debe tener de 1 a 63 caracteres."
        if (k.isEmpty() || k.length > 63) return "La AIO key debe tener de 1 a 63 caracteres."
        trabajo { if (repo.enviarAdafruit(u, k)) alTerminar() }
        return null
    }

    /* ---------------- Calibración y reinicio ---------------- */

    fun calibrar(seco: Boolean) = trabajo {
        if (repo.enviarComando(if (seco) "calibrar_seco" else "calibrar_mojado")) {
            delay(2_500)          // el ESP32 promedia 32 lecturas por sensor y guarda en NVS
            _editado.value = false
            repo.leerConfig()     // para ver los valores crudos guardados
        }
    }

    fun reiniciar() = trabajo {
        if (repo.enviarComando("reiniciar")) {
            repo.mensaje("El invernadero se está reiniciando; la app se reconectará sola.")
        }
    }

    private fun trabajo(bloque: suspend () -> Unit) {
        if (_ocupado.value) return
        viewModelScope.launch {
            _ocupado.value = true
            try {
                bloque()
            } finally {
                _ocupado.value = false
            }
        }
    }
}
