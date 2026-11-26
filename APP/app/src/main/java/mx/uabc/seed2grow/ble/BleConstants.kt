package mx.uabc.seed2grow.ble

import java.util.UUID

/**
 * TODOS los identificadores BLE del invernadero en un solo lugar.
 *
 * Reemplazar por los UUID definidos en el firmware del ESP32.
 * (Los valores de abajo YA coinciden con ESP32/main/ble.c:
 *  base 7a1cXXXX-5e2d-4b6a-9f3e-53656564324f. Si cambias el firmware,
 *  cambia también este archivo.)
 */
object BleConstants {

    /** Nombre con el que anuncia el ESP32. */
    const val DEVICE_NAME = "Seed2Grow"

    private const val SUFIJO = "-5e2d-4b6a-9f3e-53656564324f"

    val SERVICE_UUID: UUID = UUID.fromString("7a1c0001$SUFIJO")

    val CHAR_DATOS: UUID = UUID.fromString("7a1c0002$SUFIJO")      // read + notify
    val CHAR_CONTROL: UUID = UUID.fromString("7a1c0003$SUFIJO")    // write 🔒
    val CHAR_WIFI: UUID = UUID.fromString("7a1c0004$SUFIJO")       // write 🔒
    val CHAR_ADAFRUIT: UUID = UUID.fromString("7a1c0005$SUFIJO")   // write 🔒
    val CHAR_CONFIG: UUID = UUID.fromString("7a1c0006$SUFIJO")     // read + write 🔒
    val CHAR_COMANDO: UUID = UUID.fromString("7a1c0007$SUFIJO")    // write 🔒
    val CHAR_ESTADO: UUID = UUID.fromString("7a1c0008$SUFIJO")     // read + notify

    /** Descriptor estándar para activar notificaciones. */
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    /**
     * MTU que se pide al conectar. Los JSON de "datos" y "config" miden
     * ~350-450 bytes y una notificación se recorta a MTU - 3, así que hace
     * falta un MTU grande: 517 es el máximo de Android (el ESP32 acepta 512).
     */
    const val MTU_SOLICITADO = 517

    /** Passkey por defecto del firmware (BLE_PASSKEY en config.h). Solo se usa como ayuda en el mensaje. */
    const val PASSKEY_POR_DEFECTO = "123456"
}
