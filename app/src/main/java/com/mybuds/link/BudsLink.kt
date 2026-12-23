package com.mybuds.link

import kotlinx.coroutines.channels.ReceiveChannel
import java.util.UUID

/** A raw byte connection to the buds. Single use: open once, then close. */
interface BudsLink {
    val label: String

    /** Bytes from the buds. Closes when the connection drops. */
    val incoming: ReceiveChannel<ByteArray>

    /** Throws [java.io.IOException] if the connection can't be made. */
    suspend fun open()
    suspend fun write(bytes: ByteArray)
    fun close()
}

object BudsUuids {
    /** The control service. Offered over classic Bluetooth on some models and BLE on others. */
    val CONTROL: UUID = UUID.fromString("0000079a-d102-11e1-9b23-00025b00a5a5")
    val CONTROL_WRITE: UUID = UUID.fromString("0100079a-d102-11e1-9b23-00025b00a5a5")
    val SERIAL: UUID = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")
    val VENDOR_SERIAL: UUID = UUID.fromString("00001107-d102-11e1-9b23-00025b00a5a5")
}
