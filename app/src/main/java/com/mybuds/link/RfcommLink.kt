package com.mybuds.link

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

/** Classic Bluetooth serial connection. */
@SuppressLint("MissingPermission") // The screen asks for permission before connecting.
class RfcommLink(
    device: BluetoothDevice,
    uuid: UUID,
    override val label: String,
    private val scope: CoroutineScope,
    private val waitMs: Long = 0,
) : BudsLink {
    override val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    private val socket = device.createRfcommSocketToServiceRecord(uuid)

    override suspend fun open() {
        delay(waitMs)
        coroutineScope {
            var connected = false
            var timedOut = false
            // connect() ignores cancellation, so closing the socket is the only way to stop it.
            val watchdog = launch {
                try {
                    delay(CONNECT_TIMEOUT_MS)
                    timedOut = true
                } finally {
                    if (!connected) close()
                }
            }
            try {
                withContext(Dispatchers.IO) { socket.connect() }
                connected = true
            } catch (e: IOException) {
                throw if (timedOut) IOException("timed out", e) else e
            } finally {
                watchdog.cancel()
            }
        }
        scope.launch(Dispatchers.IO) { readUntilClosed() }
    }

    private fun readUntilClosed() {
        val chunk = ByteArray(1024)
        try {
            while (true) {
                val count = socket.inputStream.read(chunk)
                if (count < 0) break
                incoming.trySend(chunk.copyOf(count))
            }
        } catch (_: IOException) {
            // The normal way a socket ends, whichever side closed it.
        } finally {
            incoming.close()
        }
    }

    override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) {
        socket.outputStream.write(bytes)
    }

    override fun close() {
        try {
            socket.close()
        } catch (_: IOException) {
        }
        incoming.close()
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 12_000L
    }
}
