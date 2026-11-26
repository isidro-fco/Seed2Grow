package mx.uabc.seed2grow.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import mx.uabc.seed2grow.data.DeviceStore
import mx.uabc.seed2grow.data.Seed2GrowJson
import mx.uabc.seed2grow.data.model.ConfigEsp
import mx.uabc.seed2grow.data.model.CredencialesAdafruit
import mx.uabc.seed2grow.data.model.CredencialesWifi
import mx.uabc.seed2grow.data.model.DatosInvernadero
import mx.uabc.seed2grow.data.model.EstadoConexion
import mx.uabc.seed2grow.data.model.EstadoEsp
import mx.uabc.seed2grow.data.model.OrdenControl
import java.util.UUID
import kotlin.math.min

/**
 * Única fuente de verdad de la conexión con el invernadero.
 *
 * - Expone el estado de conexión, "datos", "estado" y "config" como StateFlow.
 * - Todas las operaciones GATT pasan por [GattOperationQueue] (una a la vez).
 * - Un "supervisor" mantiene la conexión: si se pierde, vuelve a buscar el
 *   dispositivo y reconecta con espera creciente (2 s, 4 s, … hasta 30 s).
 * - Las características protegidas (control, wifi, adafruit, config, comando)
 *   requieren emparejamiento: antes de usarlas se asegura el vínculo
 *   (Android muestra el diálogo del PIN) y, si la escritura falla por
 *   seguridad, se reintenta cuando termina el emparejamiento.
 *
 * Los permisos se piden en la pantalla de permisos antes de llegar aquí, por
 * eso se suprime el aviso MissingPermission; aun así, cada llamada al
 * Bluetooth está protegida contra SecurityException.
 */
@SuppressLint("MissingPermission")
class BleManager(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val bluetoothManager = appContext.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter
    private val deviceStore = DeviceStore(appContext)
    private val cola = GattOperationQueue()

    /* ------------------------------ Estado público ------------------------------ */

    private val _estadoConexion = MutableStateFlow(EstadoConexion.DESCONECTADO)
    val estadoConexion: StateFlow<EstadoConexion> = _estadoConexion.asStateFlow()

    private val _bluetoothEncendido = MutableStateFlow(adapter?.isEnabled == true)
    val bluetoothEncendido: StateFlow<Boolean> = _bluetoothEncendido.asStateFlow()

    private val _datos = MutableStateFlow<DatosInvernadero?>(null)
    val datos: StateFlow<DatosInvernadero?> = _datos.asStateFlow()

    /** Emite CADA "datos" recibido, aunque sea igual al anterior (para historial y confirmaciones). */
    private val _datosRecibidos = MutableSharedFlow<DatosInvernadero>(extraBufferCapacity = 16)
    val datosRecibidos: SharedFlow<DatosInvernadero> = _datosRecibidos.asSharedFlow()

    private val _estado = MutableStateFlow<EstadoEsp?>(null)
    val estado: StateFlow<EstadoEsp?> = _estado.asStateFlow()

    private val _config = MutableStateFlow<ConfigEsp?>(null)
    val config: StateFlow<ConfigEsp?> = _config.asStateFlow()

    private val _nombreDispositivo = MutableStateFlow<String?>(deviceStore.ultimoNombre)
    val nombreDispositivo: StateFlow<String?> = _nombreDispositivo.asStateFlow()

    /** Mensajes para el Snackbar (en español). */
    private val _mensajes = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val mensajes: SharedFlow<String> = _mensajes.asSharedFlow()

    val scanner = BleScanner(appContext, { adapter }, ::mensaje)

    /* ------------------------------ Estado interno ------------------------------ */

    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var senalConectado: CompletableDeferred<Int>? = null
    @Volatile private var senalServicios: CompletableDeferred<Int>? = null
    @Volatile private var senalDesconectado: CompletableDeferred<Unit>? = null
    private var supervisor: Job? = null

    private val estadoVinculo = MutableStateFlow(BluetoothDevice.BOND_NONE)

    /** Momento de la última escritura protegida: sirve para asociar el "ok"/"error" de "estado". */
    @Volatile private var ultimaEscrituraMs = 0L
    @Volatile private var mostrarOkDeLaEscritura = false
    private var avisoRecorteMostrado = false

    init {
        registrarReceptores()
    }

    /* ======================================================================= */
    /* API pública                                                             */
    /* ======================================================================= */

    fun mensaje(texto: String) {
        _mensajes.tryEmit(texto)
    }

    fun dispositivoGuardado(): String? = deviceStore.ultimaDireccion

    /** Conectar a un dispositivo elegido en la lista (se recuerda para la próxima vez). */
    fun conectar(direccion: String, nombre: String) {
        scanner.detener()
        deviceStore.guardar(direccion, nombre)
        _nombreDispositivo.value = nombre
        iniciarSupervisor(direccion, buscarPrimero = false)
    }

    /** Al abrir la app: conectarse solo al último dispositivo, si existe. */
    fun conectarGuardado() {
        val direccion = deviceStore.ultimaDireccion ?: return
        if (supervisor?.isActive == true) return     // ya se está conectando (p. ej. al girar la pantalla)
        iniciarSupervisor(direccion, buscarPrimero = true)
    }

    /** Desconexión pedida por el usuario: no se reintenta. */
    fun desconectar() {
        supervisor?.cancel()
        supervisor = null
        scanner.detener()
        cerrarGatt()
        _estadoConexion.value = EstadoConexion.DESCONECTADO
    }

    fun olvidarDispositivo() {
        desconectar()
        deviceStore.olvidar()
        _nombreDispositivo.value = null
        _datos.value = null
        _estado.value = null
        _config.value = null
    }

    suspend fun enviarOrden(orden: OrdenControl): Boolean =
        escribirProtegida(BleConstants.CHAR_CONTROL, Seed2GrowJson.encodeToString(orden), "la orden", mostrarOk = false)

    suspend fun enviarWifi(ssid: String, pass: String): Boolean =
        escribirProtegida(
            BleConstants.CHAR_WIFI,
            Seed2GrowJson.encodeToString(CredencialesWifi(ssid, pass)),
            "las credenciales Wi-Fi",
            mostrarOk = true,
        )

    suspend fun enviarAdafruit(user: String, key: String): Boolean =
        escribirProtegida(
            BleConstants.CHAR_ADAFRUIT,
            Seed2GrowJson.encodeToString(CredencialesAdafruit(user, key)),
            "las credenciales de Adafruit IO",
            mostrarOk = true,
        )

    suspend fun enviarConfig(json: String): Boolean =
        escribirProtegida(BleConstants.CHAR_CONFIG, json, "la configuración", mostrarOk = true)

    suspend fun enviarComando(comando: String): Boolean =
        escribirProtegida(BleConstants.CHAR_COMANDO, comando, "el comando", mostrarOk = true)

    /** Lee "config" (protegida: la primera vez dispara el emparejamiento). */
    suspend fun leerConfig(): Boolean {
        if (_estadoConexion.value != EstadoConexion.CONECTADO) return false
        if (!asegurarVinculo()) {
            mensaje("Sin emparejar no se puede leer la configuración del invernadero.")
            return false
        }
        var r = leer(BleConstants.CHAR_CONFIG)
        if (r.esErrorDeSeguridad) {
            delay(1_000)   // el enlace termina de cifrarse
            r = leer(BleConstants.CHAR_CONFIG)
        }
        val valor = r.value
        if (!r.exito || valor == null) {
            mensaje("No se pudo leer la configuración (${r.describir()}).")
            return false
        }
        procesar(BleConstants.CHAR_CONFIG, valor)
        return true
    }

    /* ======================================================================= */
    /* Supervisor de conexión y reconexión automática                          */
    /* ======================================================================= */

    private fun iniciarSupervisor(direccion: String, buscarPrimero: Boolean) {
        supervisor?.cancel()
        cerrarGatt()
        supervisor = scope.launch {
            var fallos = 0
            var buscar = buscarPrimero
            var avisoNoEncontrado = false
            var avisoBluetooth = false

            while (isActive) {
                // Sin Bluetooth no hay nada que hacer: se espera a que lo enciendan
                if (adapter?.isEnabled != true) {
                    _estadoConexion.value = EstadoConexion.DESCONECTADO
                    if (!avisoBluetooth) {
                        mensaje("Bluetooth está apagado. Actívalo para conectar con el invernadero.")
                        avisoBluetooth = true
                    }
                    _bluetoothEncendido.first { it }
                    buscar = true
                    continue
                }
                avisoBluetooth = false

                if (buscar) {
                    _estadoConexion.value = EstadoConexion.BUSCANDO
                    val encontrado = scanner.buscarDireccion(direccion, TIEMPO_BUSQUEDA_MS)
                    if (!encontrado) {
                        if (!avisoNoEncontrado) {
                            mensaje("No se encontró el invernadero. Revisa que esté encendido y cerca; se seguirá buscando.")
                            avisoNoEncontrado = true
                        }
                        fallos++
                        delay(espera(fallos))
                        continue
                    }
                }
                buscar = true
                avisoNoEncontrado = false

                _estadoConexion.value = EstadoConexion.CONECTANDO
                if (conectarYPreparar(direccion)) {
                    fallos = 0
                    senalDesconectado?.await()            // conectado hasta que se pierda
                    cerrarGatt()
                    if (!isActive) break
                    _estadoConexion.value = EstadoConexion.BUSCANDO
                    mensaje("Se perdió la conexión con el invernadero. Reconectando…")
                } else {
                    cerrarGatt()
                    fallos++
                    delay(espera(fallos))
                }
            }
        }
    }

    private fun espera(fallos: Int): Long =
        min(ESPERA_MIN_MS shl (fallos - 1).coerceIn(0, 4), ESPERA_MAX_MS)

    /** Conecta, pide MTU, descubre servicios, activa notificaciones y hace las lecturas iniciales. */
    private suspend fun conectarYPreparar(direccion: String): Boolean {
        val adapter = adapter ?: return false
        val device = try {
            adapter.getRemoteDevice(direccion)
        } catch (e: IllegalArgumentException) {
            return false
        }

        val conectado = CompletableDeferred<Int>()
        senalConectado = conectado
        senalDesconectado = CompletableDeferred()
        estadoVinculo.value = device.bondState

        val g = try {
            device.connectGatt(appContext, false, callback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: SecurityException) {
            mensaje("Falta el permiso de Bluetooth para conectar.")
            null
        } ?: return false
        gatt = g

        val status = withTimeoutOrNull(TIEMPO_CONEXION_MS) { conectado.await() }
        if (status != BluetoothGatt.GATT_SUCCESS) {
            Log.w(TAG, "No se pudo conectar (status $status)")
            return false
        }

        // 1) MTU grande: los JSON pasan de 400 bytes
        val mtu = cola.ejecutar("MTU") { g.requestMtu(BleConstants.MTU_SOLICITADO) }
        if (!mtu.exito) Log.w(TAG, "No se pudo cambiar el MTU: ${mtu.describir()}")

        // 2) Servicios (en este punto no hay otra operación en curso)
        val servicios = CompletableDeferred<Int>()
        senalServicios = servicios
        val iniciado = try {
            g.discoverServices()
        } catch (e: SecurityException) {
            false
        }
        val stServicios = if (iniciado) withTimeoutOrNull(TIEMPO_SERVICIOS_MS) { servicios.await() } else null
        if (stServicios != BluetoothGatt.GATT_SUCCESS || g.getService(BleConstants.SERVICE_UUID) == null) {
            mensaje("El dispositivo no tiene el servicio de Seed2Grow. ¿Es el invernadero correcto?")
            return false
        }

        // 3) Notificaciones de "datos" y "estado"
        activarNotificaciones(BleConstants.CHAR_DATOS)
        activarNotificaciones(BleConstants.CHAR_ESTADO)

        // 4) Lecturas iniciales (no protegidas)
        leer(BleConstants.CHAR_DATOS).value?.let { procesar(BleConstants.CHAR_DATOS, it) }
        leer(BleConstants.CHAR_ESTADO).value?.let { procesar(BleConstants.CHAR_ESTADO, it) }

        if (senalDesconectado?.isCompleted == true) return false

        val nombre = runCatching { device.name }.getOrNull() ?: deviceStore.ultimoNombre ?: BleConstants.DEVICE_NAME
        deviceStore.guardar(direccion, nombre)
        _nombreDispositivo.value = nombre
        _estadoConexion.value = EstadoConexion.CONECTADO

        // 5) "config" es protegida: la primera vez Android pide el PIN
        scope.launch { leerConfig() }
        return true
    }

    private fun cerrarGatt() {
        val g = gatt ?: return
        gatt = null
        cola.cancelar()
        senalConectado?.complete(GattResult.STATUS_DESCONECTADO)
        senalServicios?.complete(GattResult.STATUS_DESCONECTADO)
        try {
            g.disconnect()
            g.close()   // libera el cliente GATT: sin esto Android deja conexiones colgadas
        } catch (e: SecurityException) {
            Log.w(TAG, "No se pudo cerrar el GATT", e)
        }
    }

    /* ======================================================================= */
    /* Operaciones GATT (todas por la cola)                                    */
    /* ======================================================================= */

    private fun caracteristica(uuid: UUID): BluetoothGattCharacteristic? =
        gatt?.getService(BleConstants.SERVICE_UUID)?.getCharacteristic(uuid)

    private suspend fun leer(uuid: UUID): GattResult {
        val g = gatt ?: return GattResult(GattResult.STATUS_DESCONECTADO)
        val ch = caracteristica(uuid) ?: return GattResult(GattResult.STATUS_SIN_CARACTERISTICA)
        return cola.ejecutar("leer ${nombreDe(uuid)}") { g.readCharacteristic(ch) }
    }

    private suspend fun escribir(uuid: UUID, valor: ByteArray): GattResult {
        val g = gatt ?: return GattResult(GattResult.STATUS_DESCONECTADO)
        val ch = caracteristica(uuid) ?: return GattResult(GattResult.STATUS_SIN_CARACTERISTICA)
        return cola.ejecutar("escribir ${nombreDe(uuid)}") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(ch, valor, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) ==
                    BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                run {
                    ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    ch.value = valor
                    g.writeCharacteristic(ch)
                }
            }
        }
    }

    private suspend fun activarNotificaciones(uuid: UUID): Boolean {
        val g = gatt ?: return false
        val ch = caracteristica(uuid) ?: return false
        val cccd = ch.getDescriptor(BleConstants.CCCD_UUID) ?: return false
        if (!g.setCharacteristicNotification(ch, true)) return false
        val valor = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        val r = cola.ejecutar("CCCD ${nombreDe(uuid)}") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeDescriptor(cccd, valor) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                run {
                    cccd.value = valor
                    g.writeDescriptor(cccd)
                }
            }
        }
        return r.exito
    }

    /**
     * Escritura en una característica protegida:
     * asegura el emparejamiento, escribe y, si falla por seguridad, reintenta una vez.
     */
    private suspend fun escribirProtegida(uuid: UUID, texto: String, que: String, mostrarOk: Boolean): Boolean {
        if (_estadoConexion.value != EstadoConexion.CONECTADO) {
            mensaje("No hay conexión con el invernadero: no se pudo enviar $que.")
            return false
        }
        if (!asegurarVinculo()) {
            mensaje("Emparejamiento rechazado o cancelado: no se pudo enviar $que.")
            return false
        }
        val bytes = texto.toByteArray(Charsets.UTF_8)
        mostrarOkDeLaEscritura = mostrarOk
        ultimaEscrituraMs = SystemClock.elapsedRealtime()

        var r = escribir(uuid, bytes)
        if (r.esErrorDeSeguridad) {
            // El vínculo pudo haberse perdido en el ESP32 o el enlace aún se está cifrando
            if (asegurarVinculo()) {
                delay(1_000)
                ultimaEscrituraMs = SystemClock.elapsedRealtime()
                r = escribir(uuid, bytes)
            }
        }
        if (!r.exito) {
            ultimaEscrituraMs = 0
            mensaje("No se pudo enviar $que: ${r.describir()}.")
            return false
        }
        return true
    }

    /**
     * Garantiza que el teléfono esté emparejado con el ESP32.
     * Si no lo está, inicia el emparejamiento (Android muestra el diálogo del PIN)
     * y espera a que termine.
     */
    private suspend fun asegurarVinculo(): Boolean {
        val device = gatt?.device ?: return false
        val actual = try {
            device.bondState
        } catch (e: SecurityException) {
            return false
        }
        if (actual == BluetoothDevice.BOND_BONDED) return true
        estadoVinculo.value = actual
        if (actual == BluetoothDevice.BOND_NONE) {
            mensaje("Emparejando con el invernadero: escribe su PIN de 6 dígitos (por defecto ${BleConstants.PASSKEY_POR_DEFECTO}).")
            val iniciado = try {
                device.createBond()
            } catch (e: SecurityException) {
                false
            }
            if (!iniciado) return false
        }
        val final = withTimeoutOrNull(TIEMPO_VINCULO_MS) {
            estadoVinculo.first { it != BluetoothDevice.BOND_NONE }      // BONDING o BONDED
            estadoVinculo.first { it != BluetoothDevice.BOND_BONDING }   // BONDED o NONE
        }
        return final == BluetoothDevice.BOND_BONDED
    }

    /* ======================================================================= */
    /* Datos recibidos                                                         */
    /* ======================================================================= */

    private fun procesar(uuid: UUID, bytes: ByteArray) {
        val texto = bytes.toString(Charsets.UTF_8)
        when (uuid) {
            BleConstants.CHAR_DATOS -> {
                val d = parsear<DatosInvernadero>(texto)
                if (d != null) {
                    _datos.value = d
                    _datosRecibidos.tryEmit(d)
                } else {
                    avisarRecorte()
                }
            }
            BleConstants.CHAR_ESTADO -> parsear<EstadoEsp>(texto)?.let { e ->
                _estado.value = e
                revisarRespuesta(e)
            }
            BleConstants.CHAR_CONFIG -> parsear<ConfigEsp>(texto)?.let { _config.value = it }
        }
    }

    private inline fun <reified T> parsear(texto: String): T? = try {
        Seed2GrowJson.decodeFromString<T>(texto)
    } catch (e: Exception) {
        Log.w(TAG, "JSON inválido (${texto.length} bytes): ${e.message}")
        null
    }

    /** Si "datos" llega cortado casi siempre es porque el MTU quedó pequeño. */
    private fun avisarRecorte() {
        if (avisoRecorteMostrado) return
        avisoRecorteMostrado = true
        mensaje("Los datos llegan incompletos: el teléfono no aceptó un MTU grande. Desconecta y vuelve a conectar.")
    }

    /**
     * El ESP32 responde a cada escritura en "estado" con "ok" o "error".
     * Solo se toma en cuenta si llega poco después de una escritura nuestra.
     */
    private fun revisarRespuesta(e: EstadoEsp) {
        val desde = ultimaEscrituraMs
        if (desde == 0L || SystemClock.elapsedRealtime() - desde > VENTANA_RESPUESTA_MS) return
        when {
            e.error != null -> {
                ultimaEscrituraMs = 0
                mensaje("El invernadero rechazó la orden: ${e.error}")
            }
            e.ok != null -> {
                ultimaEscrituraMs = 0
                if (mostrarOkDeLaEscritura) mensaje("Invernadero: ${e.ok}")
            }
        }
    }

    /* ======================================================================= */
    /* Callback GATT (corre en un hilo de Binder)                              */
    /* ======================================================================= */

    private val callback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            // Un GATT ya cerrado con close() no recibe callbacks, así que todo lo que llega es del actual
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                senalConectado?.complete(status)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                Log.i(TAG, "Desconectado (status $status)")
                senalConectado?.complete(if (status == BluetoothGatt.GATT_SUCCESS) -1 else status)
                senalServicios?.complete(-1)
                cola.cancelar()
                senalDesconectado?.complete(Unit)
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            senalServicios?.complete(status)
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            Log.i(TAG, "MTU = $mtu (status $status)")
            cola.completar(GattResult(status))
        }

        // Android 13+
        override fun onCharacteristicRead(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int,
        ) {
            cola.completar(GattResult(status, value))
        }

        // Android 12 o inferior
        @Deprecated("Solo para Android 12 o inferior")
        override fun onCharacteristicRead(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            @Suppress("DEPRECATION")
            cola.completar(GattResult(status, characteristic.value))
        }

        override fun onCharacteristicWrite(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            cola.completar(GattResult(status))
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            cola.completar(GattResult(status))
        }

        // Android 13+
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            procesar(characteristic.uuid, value)
        }

        // Android 12 o inferior
        @Deprecated("Solo para Android 12 o inferior")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            @Suppress("DEPRECATION")
            val valor = characteristic.value ?: return
            procesar(characteristic.uuid, valor)
        }
    }

    /* ======================================================================= */
    /* Receptores del sistema: Bluetooth encendido/apagado y emparejamiento     */
    /* ======================================================================= */

    private fun registrarReceptores() {
        val receptor = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.action) {
                    BluetoothAdapter.ACTION_STATE_CHANGED -> {
                        val st = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                        _bluetoothEncendido.value = st == BluetoothAdapter.STATE_ON
                        if (st == BluetoothAdapter.STATE_TURNING_OFF || st == BluetoothAdapter.STATE_OFF) {
                            // Al apagar el Bluetooth no siempre llega la desconexión: se fuerza
                            senalDesconectado?.complete(Unit)
                            cola.cancelar()
                        }
                    }
                    BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                        val dev = IntentCompat.getParcelableExtra(
                            intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java,
                        )
                        if (dev?.address != gatt?.device?.address) return
                        val nuevo = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
                        val previo = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_NONE)
                        estadoVinculo.value = nuevo
                        if (nuevo == BluetoothDevice.BOND_BONDED) {
                            mensaje("Teléfono emparejado con el invernadero.")
                        } else if (previo == BluetoothDevice.BOND_BONDING && nuevo == BluetoothDevice.BOND_NONE) {
                            mensaje("Emparejamiento rechazado: revisa el PIN del invernadero.")
                        }
                    }
                }
            }
        }
        val filtro = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }
        // Son broadcasts del sistema: llegan aunque el receptor no esté exportado
        ContextCompat.registerReceiver(appContext, receptor, filtro, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun nombreDe(uuid: UUID): String = when (uuid) {
        BleConstants.CHAR_DATOS -> "datos"
        BleConstants.CHAR_CONTROL -> "control"
        BleConstants.CHAR_WIFI -> "wifi"
        BleConstants.CHAR_ADAFRUIT -> "adafruit"
        BleConstants.CHAR_CONFIG -> "config"
        BleConstants.CHAR_COMANDO -> "comando"
        BleConstants.CHAR_ESTADO -> "estado"
        else -> uuid.toString()
    }

    private companion object {
        const val TAG = "BleManager"
        const val TIEMPO_BUSQUEDA_MS = 10_000L
        const val TIEMPO_CONEXION_MS = 15_000L
        const val TIEMPO_SERVICIOS_MS = 10_000L
        const val TIEMPO_VINCULO_MS = 60_000L
        const val VENTANA_RESPUESTA_MS = 5_000L
        const val ESPERA_MIN_MS = 2_000L
        const val ESPERA_MAX_MS = 30_000L
    }
}
