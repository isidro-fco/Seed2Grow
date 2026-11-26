package mx.uabc.seed2grow.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import mx.uabc.seed2grow.R
import mx.uabc.seed2grow.data.CampoConfig
import mx.uabc.seed2grow.data.GrupoConfig
import mx.uabc.seed2grow.data.TipoCampo
import mx.uabc.seed2grow.data.WifiQr
import mx.uabc.seed2grow.data.model.ConfigEsp
import mx.uabc.seed2grow.data.model.EstadoConexion
import mx.uabc.seed2grow.data.model.EstadoEsp
import mx.uabc.seed2grow.ui.LocalTema
import mx.uabc.seed2grow.ui.components.Acento
import mx.uabc.seed2grow.ui.components.Aviso
import mx.uabc.seed2grow.ui.components.BarraProgreso
import mx.uabc.seed2grow.ui.components.Boton
import mx.uabc.seed2grow.ui.components.CampoAjuste
import mx.uabc.seed2grow.ui.components.EncabezadoTarjeta
import mx.uabc.seed2grow.ui.components.IconoS2G
import mx.uabc.seed2grow.ui.components.Interruptor
import mx.uabc.seed2grow.ui.components.Segmentado
import mx.uabc.seed2grow.ui.components.Tarjeta
import mx.uabc.seed2grow.ui.components.TipoBoton
import mx.uabc.seed2grow.ui.components.TituloSeccion
import mx.uabc.seed2grow.ui.theme.ModoTema
import mx.uabc.seed2grow.ui.theme.S2G
import mx.uabc.seed2grow.viewmodel.AppViewModelProvider
import mx.uabc.seed2grow.viewmodel.ConfigViewModel

/** Apariencia, Wi-Fi, Adafruit IO, umbrales y tiempos, calibración de suelo y reinicio. */
@Composable
fun ConfigScreen(vm: ConfigViewModel = viewModel(factory = AppViewModelProvider.Factory)) {
    val config by vm.config.collectAsStateWithLifecycle()
    val estado by vm.estado.collectAsStateWithLifecycle()
    val conexion by vm.estadoConexion.collectAsStateWithLifecycle()
    val valores by vm.valores.collectAsStateWithLifecycle()
    val errores by vm.errores.collectAsStateWithLifecycle()
    val renovOn by vm.renovOn.collectAsStateWithLifecycle()
    val ocupado by vm.ocupado.collectAsStateWithLifecycle()
    val editado by vm.editado.collectAsStateWithLifecycle()
    val conectado = conexion == EstadoConexion.CONECTADO
    val habilitado = conectado && !ocupado

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!conectado) Aviso("Sin conexión: conéctate al invernadero para cambiar la configuración.")
        if (ocupado) BarraProgreso()

        SeccionApariencia()
        SeccionConexion(estado = estado, habilitado = habilitado, vm = vm)

        // ---------------- Umbrales y tiempos ----------------
        TituloSeccion("Automatización")
        if (config == null) {
            Tarjeta {
                EncabezadoTarjeta(R.drawable.ic_settings, Acento.NEUTRO, "Umbrales y tiempos")
                Text(
                    if (conectado) "Leyendo la configuración… (si es la primera vez, acepta el emparejamiento)."
                    else "Se mostrará al conectar.",
                    style = S2G.textos.body,
                    color = S2G.colores.textMuted,
                )
                if (conectado) {
                    Boton("Leer configuración", onClick = vm::releerConfig, tipo = TipoBoton.CONTORNO, habilitado = habilitado, modifier = Modifier.fillMaxWidth())
                }
            }
        } else {
            GrupoConfig.entries.forEach { grupo ->
                val info = infoGrupo(grupo)
                Tarjeta {
                    EncabezadoTarjeta(
                        info.icono, info.acento, grupo.titulo, info.subtitulo,
                        derecha = if (grupo == GrupoConfig.RENOVACION) {
                            { Interruptor(renovOn, vm::cambiarRenovacion, habilitado) }
                        } else {
                            null
                        },
                    )
                    CampoConfig.entries.filter { it.grupo == grupo }.chunked(2).forEach { fila ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
                            fila.forEach { campo ->
                                CampoNumerico(
                                    campo = campo,
                                    valor = valores[campo].orEmpty(),
                                    error = errores[campo],
                                    habilitado = habilitado,
                                    onCambio = { vm.cambiar(campo, it) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Boton("Guardar configuración", onClick = vm::guardarConfig, habilitado = habilitado, modifier = Modifier.weight(1f))
                if (editado) {
                    Boton("Descartar", onClick = vm::descartarCambios, tipo = TipoBoton.CONTORNO, habilitado = !ocupado)
                }
            }
        }

        TituloSeccion("Sensores")
        SeccionCalibracion(config = config, habilitado = habilitado, vm = vm)
        TituloSeccion("Dispositivo")
        SeccionReinicio(habilitado = habilitado, onReiniciar = vm::reiniciar)
    }
}

private class InfoGrupo(@DrawableRes val icono: Int, val acento: Acento, val subtitulo: String?)

private fun infoGrupo(g: GrupoConfig): InfoGrupo = when (g) {
    GrupoConfig.RIEGO -> InfoGrupo(R.drawable.ic_drop, Acento.HUMEDAD, "Bomba de agua")
    GrupoConfig.EXTRACTOR -> InfoGrupo(R.drawable.ic_fan, Acento.TEMPERATURA, "Ventilador 2 · saca aire")
    GrupoConfig.INYECTOR -> InfoGrupo(R.drawable.ic_fan, Acento.HUMEDAD, "Ventilador 1 · mete aire")
    GrupoConfig.SEGURIDAD -> InfoGrupo(R.drawable.ic_alert, Acento.PELIGRO, null)
    GrupoConfig.RENOVACION -> InfoGrupo(R.drawable.ic_wind, Acento.PRIMARIO, "Enciende ambos ventiladores juntos")
    GrupoConfig.LUZ -> InfoGrupo(R.drawable.ic_sun, Acento.LUZ, "Modo cultivo")
    GrupoConfig.MANUAL -> InfoGrupo(R.drawable.ic_hand, Acento.PRESION, null)
}

@Composable
private fun CampoNumerico(
    campo: CampoConfig,
    valor: String,
    error: String?,
    habilitado: Boolean,
    onCambio: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val teclado = when (campo.tipo) {
        TipoCampo.ENTERO -> KeyboardType.Number
        TipoCampo.DECIMAL -> KeyboardType.Decimal
        TipoCampo.HORA -> KeyboardType.Text
    }
    CampoAjuste(
        etiqueta = campo.etiqueta,
        valor = valor,
        onCambio = onCambio,
        unidad = campo.unidad,
        error = error,
        habilitado = habilitado,
        teclado = KeyboardOptions(keyboardType = teclado),
        modifier = modifier,
    )
}

@Composable
private fun CampoSecreto(valor: String, onCambio: (String) -> Unit, etiqueta: String, habilitado: Boolean) {
    var visible by rememberSaveable { mutableStateOf(false) }
    CampoAjuste(
        etiqueta = etiqueta,
        valor = valor,
        onCambio = onCambio,
        habilitado = habilitado,
        transformacion = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        teclado = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
        derecha = {
            TextButton(onClick = { visible = !visible }) {
                Text(if (visible) "Ocultar" else "Mostrar", style = S2G.textos.label, color = S2G.colores.primary)
            }
        },
    )
}

/* ======================================================================= */
/* Apariencia                                                              */
/* ======================================================================= */

@Composable
private fun SeccionApariencia() {
    val tema = LocalTema.current
    val modo by tema.modo.collectAsStateWithLifecycle()
    Tarjeta {
        EncabezadoTarjeta(R.drawable.ic_palette, Acento.PRESION, "Apariencia", "Tema de la aplicación")
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OpcionTema("Claro", R.drawable.ic_sun, modo == ModoTema.CLARO, { tema.cambiar(ModoTema.CLARO) }, Modifier.weight(1f)) {
                VistaPrevia(Color(0xFFF3F5EE), Color.White, Color(0xFF2E7D4F))
            }
            OpcionTema("Oscuro", R.drawable.ic_moon, modo == ModoTema.OSCURO, { tema.cambiar(ModoTema.OSCURO) }, Modifier.weight(1f)) {
                VistaPrevia(Color(0xFF0D1310), Color(0xFF151D18), Color(0xFF7DD49A))
            }
            OpcionTema("Sistema", R.drawable.ic_phone, modo == ModoTema.SISTEMA, { tema.cambiar(ModoTema.SISTEMA) }, Modifier.weight(1f)) {
                Row(Modifier.fillMaxSize()) {
                    VistaPrevia(Color(0xFFF3F5EE), Color.White, Color(0xFF2E7D4F), Modifier.weight(1f), redondeo = false)
                    VistaPrevia(Color(0xFF0D1310), Color(0xFF151D18), Color(0xFF7DD49A), Modifier.weight(1f), redondeo = false)
                }
            }
        }
    }
}

@Composable
private fun OpcionTema(
    texto: String,
    @DrawableRes icono: Int,
    seleccionado: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    vista: @Composable () -> Unit,
) {
    val c = S2G.colores
    val forma = RoundedCornerShape(16.dp)
    val color = if (seleccionado) c.onPrimaryContainer else c.textMuted
    Column(
        modifier
            .fillMaxHeight()
            .clip(forma)
            .background(if (seleccionado) c.primaryContainer else c.surface2)
            .then(if (seleccionado) Modifier.border(2.dp, c.primary, forma) else Modifier)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(10.dp))) { vista() }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconoS2G(icono, color, 16.dp)
            Text(texto, style = S2G.textos.label, color = color)
        }
    }
}

/** Miniatura del tema: fondo, una "tarjeta" y una barra del color primario. */
@Composable
private fun VistaPrevia(fondo: Color, tarjeta: Color, primario: Color, modifier: Modifier = Modifier.fillMaxSize(), redondeo: Boolean = true) {
    Box(modifier.fillMaxHeight().background(fondo)) {
        Box(
            Modifier.offset(8.dp, 10.dp).width(if (redondeo) 44.dp else 30.dp).height(20.dp)
                .clip(RoundedCornerShape(5.dp)).background(tarjeta),
        )
        Box(
            Modifier.offset(8.dp, 38.dp).width(if (redondeo) 24.dp else 18.dp).height(6.dp)
                .clip(RoundedCornerShape(3.dp)).background(primario),
        )
    }
}

/* ======================================================================= */
/* Wi-Fi y Adafruit IO                                                      */
/* ======================================================================= */

/** Estado de una credencial según lo que reporta el ESP32 en "estado". */
private enum class EstadoCredencial { CONECTADO, CONFIGURADO, SIN_CONFIG, DESCONOCIDO }

private fun estadoDe(valor: String?): EstadoCredencial = when (valor) {
    null, "desconocido" -> EstadoCredencial.DESCONOCIDO
    "conectado" -> EstadoCredencial.CONECTADO
    "sin_config" -> EstadoCredencial.SIN_CONFIG
    else -> EstadoCredencial.CONFIGURADO   // guardado pero sin conexión ahora mismo
}

private enum class PestanaConexion(val titulo: String) { WIFI("Red Wi‑Fi"), ADAFRUIT("Adafruit IO") }

/**
 * Si el ESP32 ya tiene Wi-Fi o Adafruit IO configurados, muestra su estado y un
 * botón "Modificar conexión" que abre un diálogo con una pestaña para cada uno.
 * Si no tiene ninguno (primera configuración), muestra los formularios directamente.
 */
@Composable
private fun SeccionConexion(estado: EstadoEsp?, habilitado: Boolean, vm: ConfigViewModel) {
    val wifi = estadoDe(estado?.wifi)
    val mqtt = estadoDe(estado?.mqtt)
    val algunoConfigurado = wifi in listOf(EstadoCredencial.CONECTADO, EstadoCredencial.CONFIGURADO) ||
        mqtt in listOf(EstadoCredencial.CONECTADO, EstadoCredencial.CONFIGURADO)
    var dialogo by remember { mutableStateOf<PestanaConexion?>(null) }

    if (!algunoConfigurado) {
        Tarjeta {
            EncabezadoTarjeta(R.drawable.ic_wifi, Acento.HUMEDAD, "Wi‑Fi del invernadero")
            FormularioWifi(estado?.ssid.orEmpty(), habilitado, vm, alGuardar = {})
        }
        Tarjeta {
            EncabezadoTarjeta(R.drawable.ic_cloud, Acento.HUMEDAD, "Adafruit IO")
            FormularioAdafruit(estado?.aioUser.orEmpty(), habilitado, vm, alGuardar = {})
        }
        return
    }

    Tarjeta {
        EncabezadoTarjeta(R.drawable.ic_cloud, Acento.HUMEDAD, "Conexión a internet")
        FilaCredencial(
            titulo = "Wi‑Fi",
            estado = wifi,
            detalle = when (wifi) {
                EstadoCredencial.CONECTADO -> "${estado?.ssid}" + (estado?.rssi?.let { " · $it dBm" } ?: "")
                EstadoCredencial.CONFIGURADO -> "Red \"${estado?.ssid}\" guardada, sin conexión"
                else -> "Sin configurar"
            },
        )
        FilaCredencial(
            titulo = "Adafruit IO",
            estado = mqtt,
            detalle = when (mqtt) {
                EstadoCredencial.CONECTADO -> "Conectado" + estado?.aioUser?.takeIf { it.isNotEmpty() }?.let { " como $it" }.orEmpty()
                EstadoCredencial.CONFIGURADO ->
                    if (wifi == EstadoCredencial.CONECTADO) "Credenciales guardadas, sin conexión (revisa usuario y key)"
                    else "Credenciales guardadas, esperando Wi‑Fi"
                else -> "Sin configurar"
            },
        )
        Boton(
            "Modificar conexión",
            onClick = {
                // Abre en la pestaña que falta configurar, o en Wi-Fi
                dialogo = if (wifi == EstadoCredencial.SIN_CONFIG) PestanaConexion.WIFI
                else if (mqtt == EstadoCredencial.SIN_CONFIG) PestanaConexion.ADAFRUIT
                else PestanaConexion.WIFI
            },
            tipo = TipoBoton.CONTORNO,
            habilitado = habilitado,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    dialogo?.let { inicial ->
        DialogoConexion(
            inicial = inicial,
            estado = estado,
            habilitado = habilitado,
            vm = vm,
            alCerrar = { dialogo = null },
        )
    }
}

@Composable
private fun FilaCredencial(titulo: String, estado: EstadoCredencial, detalle: String) {
    val c = S2G.colores
    val (fondo, frente, icono) = when (estado) {
        EstadoCredencial.CONECTADO -> Triple(c.primary, c.onPrimary, R.drawable.ic_check)
        EstadoCredencial.CONFIGURADO -> Triple(c.light, c.surface, R.drawable.ic_alert)
        else -> Triple(c.danger, c.surface, R.drawable.ic_alert)
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surface2).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.clip(CircleShape).background(fondo).padding(4.dp)) {
            IconoS2G(icono, frente, 14.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(titulo, style = S2G.textos.label, color = c.text)
            Text(detalle, style = S2G.textos.caption, color = c.textMuted)
        }
    }
}

/** Diálogo con una pestaña para la red y otra para la key; cada una se guarda por separado. */
@Composable
private fun DialogoConexion(
    inicial: PestanaConexion,
    estado: EstadoEsp?,
    habilitado: Boolean,
    vm: ConfigViewModel,
    alCerrar: () -> Unit,
) {
    var pestana by remember { mutableStateOf(inicial) }
    AlertDialog(
        onDismissRequest = alCerrar,
        containerColor = S2G.colores.surface,
        title = { Text("Modificar conexión", style = S2G.textos.title, color = S2G.colores.text) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Segmentado(
                    opciones = PestanaConexion.entries,
                    seleccion = pestana,
                    etiqueta = { it.titulo },
                    onSeleccion = { pestana = it },
                )
                when (pestana) {
                    PestanaConexion.WIFI -> FormularioWifi(estado?.ssid.orEmpty(), habilitado, vm, alGuardar = alCerrar)
                    PestanaConexion.ADAFRUIT -> FormularioAdafruit(estado?.aioUser.orEmpty(), habilitado, vm, alGuardar = alCerrar)
                }
            }
        },
        confirmButton = { TextButton(onClick = alCerrar) { Text("Cerrar") } },
    )
}

@Composable
private fun FormularioWifi(ssidActual: String, habilitado: Boolean, vm: ConfigViewModel, alGuardar: () -> Unit) {
    var ssid by rememberSaveable { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }        // no se guarda en el estado de la pantalla
    var error by remember { mutableStateOf<String?>(null) }
    var avisoQr by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    // Prellenar con la red que reporta el ESP32 (el SSID sí se puede leer)
    LaunchedEffect(ssidActual) { if (ssid.isEmpty() && ssidActual.isNotEmpty()) ssid = ssidActual }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Boton(
            "Escanear código QR del Wi‑Fi",
            onClick = {
                error = null
                avisoQr = null
                WifiQr.escanear(
                    context,
                    alLeer = { red ->
                        ssid = red.ssid
                        pass = red.pass
                        avisoQr = red.advertencia
                            ?: "Red \"${red.ssid}\" leída del QR. Revisa los datos y pulsa \"Guardar Wi‑Fi\"."
                    },
                    alFallar = { error = it },
                )
            },
            tipo = TipoBoton.TONAL,
            habilitado = habilitado,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "En otro teléfono conectado a la red: Ajustes → Wi‑Fi → tu red → Compartir (muestra un QR). " +
                "También sirve la etiqueta QR que traen algunos módems.",
            style = S2G.textos.caption,
            color = S2G.colores.textMuted,
        )
        avisoQr?.let { Text(it, color = S2G.colores.primary, style = S2G.textos.caption) }
        CampoAjuste(
            etiqueta = "Nombre de la red (SSID)",
            valor = ssid,
            onCambio = { ssid = it; error = null; avisoQr = null },
            habilitado = habilitado,
            modifier = Modifier.fillMaxWidth(),
        )
        CampoSecreto(pass, { pass = it; error = null }, "Contraseña", habilitado)
        Text(
            "Por seguridad el ESP32 no permite leer la contraseña guardada: escríbela de nuevo para cambiarla. " +
                "Déjala vacía si la red es abierta.",
            style = S2G.textos.caption,
            color = S2G.colores.textMuted,
        )
        error?.let { Text(it, color = S2G.colores.danger, style = S2G.textos.caption) }
        Boton(
            "Guardar Wi‑Fi",
            onClick = { error = vm.guardarWifi(ssid, pass) { pass = ""; avisoQr = null; alGuardar() } },
            habilitado = habilitado,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun FormularioAdafruit(userActual: String, habilitado: Boolean, vm: ConfigViewModel, alGuardar: () -> Unit) {
    var user by rememberSaveable { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    // Prellenar con el usuario que reporta el ESP32 (la key nunca se puede leer)
    LaunchedEffect(userActual) { if (user.isEmpty() && userActual.isNotEmpty()) user = userActual }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CampoAjuste(
            etiqueta = "Usuario (AIO username)",
            valor = user,
            onCambio = { user = it; error = null },
            habilitado = habilitado,
            modifier = Modifier.fillMaxWidth(),
        )
        CampoSecreto(key, { key = it; error = null }, "AIO key", habilitado)
        Text(
            "El firmware ya trae unas credenciales grabadas (secrets.h). Lo que guardes aquí " +
                "las reemplaza. La AIO key no se puede leer del ESP32. Al guardar, el cliente MQTT se reinicia.",
            style = S2G.textos.caption,
            color = S2G.colores.textMuted,
        )
        Text(
            "Feeds que debe tener tu cuenta (10), dentro del grupo Seed2Grow (key seed2grow.<nombre>): " +
                "temperatura, humedad, luz, suelo-promedio, estado-bomba, estado-inyector, estado-extractor, " +
                "control-bomba, control-inyector, control-extractor.",
            style = S2G.textos.caption,
            color = S2G.colores.textMuted,
        )
        error?.let { Text(it, color = S2G.colores.danger, style = S2G.textos.caption) }
        Boton(
            "Guardar Adafruit IO",
            onClick = { error = vm.guardarAdafruit(user, key) { key = ""; alGuardar() } },
            habilitado = habilitado,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/* ======================================================================= */
/* Calibración y reinicio                                                  */
/* ======================================================================= */

@Composable
private fun SeccionCalibracion(config: ConfigEsp?, habilitado: Boolean, vm: ConfigViewModel) {
    var confirmar by remember { mutableStateOf<Boolean?>(null) }   // true = seco, false = mojado
    val c = S2G.colores

    Tarjeta {
        EncabezadoTarjeta(R.drawable.ic_target, Acento.SUELO, "Calibración del suelo", "Sensores FC-28")
        Paso(1, "Saca los sensores de la tierra y sécalos (o clávalos en tierra seca) → Calibrar seco.")
        Paso(2, "Mételos en tierra bien mojada o en agua hasta la línea de las pistas → Calibrar mojado.")
        Text(
            "En el aire el FC-28 suele leer 4095, igual que un sensor desconectado. Mejor calibrar “seco” en tierra seca real.",
            style = S2G.textos.caption,
            color = c.text,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.lightContainer)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Boton("Calibrar seco", onClick = { confirmar = true }, tipo = TipoBoton.TONAL, habilitado = habilitado, modifier = Modifier.weight(1f))
            Boton("Calibrar mojado", onClick = { confirmar = false }, tipo = TipoBoton.TONAL, habilitado = habilitado, modifier = Modifier.weight(1f))
        }
        if (config == null) {
            Text("Los valores guardados se mostrarán al leer la configuración.", style = S2G.textos.caption, color = c.textMuted)
        } else {
            TablaCalibracion(config)
            Text("Valores crudos guardados (0–4095)", style = S2G.textos.caption, color = c.textSubtle)
        }
        Boton("Volver a leer", onClick = vm::releerConfig, tipo = TipoBoton.CONTORNO, habilitado = habilitado, modifier = Modifier.fillMaxWidth())
    }

    confirmar?.let { seco ->
        AlertDialog(
            onDismissRequest = { confirmar = null },
            containerColor = S2G.colores.surface,
            title = { Text(if (seco) "Calibrar SECO" else "Calibrar MOJADO") },
            text = {
                Text(
                    if (seco) "¿Los 5 sensores están fuera de la tierra y secos (o en tierra completamente seca)?"
                    else "¿Los 5 sensores están en tierra bien mojada o en agua?",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmar = null
                    vm.calibrar(seco)
                }) { Text("Calibrar") }
            },
            dismissButton = { TextButton(onClick = { confirmar = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun Paso(numero: Int, texto: String) {
    val c = S2G.colores
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "$numero",
            style = S2G.textos.label,
            color = c.soil,
            modifier = Modifier.clip(CircleShape).background(c.soilContainer).padding(horizontal = 8.dp, vertical = 2.dp),
        )
        Text(texto, style = S2G.textos.caption, color = c.text, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun TablaCalibracion(config: ConfigEsp) {
    val c = S2G.colores
    val forma = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().clip(forma).border(1.dp, c.border, forma)) {
        FilaTabla("Sensor", "Seco", "Mojado", c.surface2, S2G.textos.caption, c.textMuted)
        for (i in 0 until 5) {
            FilaTabla(
                "#${i + 1}",
                config.calSeco.getOrNull(i)?.toString() ?: "--",
                config.calMojado.getOrNull(i)?.toString() ?: "--",
                if (i % 2 == 0) c.surface else c.bg,
                S2G.textos.mono,
                c.text,
            )
        }
    }
}

@Composable
private fun FilaTabla(
    a: String,
    b: String,
    d: String,
    fondo: Color,
    estilo: androidx.compose.ui.text.TextStyle,
    color: Color,
) {
    Row(Modifier.fillMaxWidth().background(fondo).padding(horizontal = 14.dp, vertical = 9.dp)) {
        Text(a, style = estilo, color = color, modifier = Modifier.weight(1f))
        Text(b, style = estilo, color = color, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        Text(d, style = estilo, color = color, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun SeccionReinicio(habilitado: Boolean, onReiniciar: () -> Unit) {
    var confirmar by remember { mutableStateOf(false) }
    Tarjeta {
        EncabezadoTarjeta(
            R.drawable.ic_power, Acento.PELIGRO, "Reiniciar el ESP32",
            "La configuración guardada no se pierde y la app se reconecta sola.",
        )
        Boton("Reiniciar", onClick = { confirmar = true }, tipo = TipoBoton.PELIGRO, habilitado = habilitado, modifier = Modifier.fillMaxWidth())
    }
    if (confirmar) {
        AlertDialog(
            onDismissRequest = { confirmar = false },
            containerColor = S2G.colores.surface,
            title = { Text("¿Reiniciar el invernadero?") },
            text = { Text("Durante unos segundos no habrá control ni lecturas.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmar = false
                    onReiniciar()
                }) { Text("Reiniciar", color = S2G.colores.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmar = false }) { Text("Cancelar") } },
        )
    }
}
