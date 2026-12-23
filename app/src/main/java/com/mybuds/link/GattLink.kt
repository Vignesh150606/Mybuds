package com.mybuds.link

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID

/** Bluetooth Low Energy connection, as used by the published Nord Buds 3 Pro work. */
@SuppressLint("MissingPermission") // The screen asks for permission before connecting.
class GattLink(
    private val context: Context,
    private val device: BluetoothDevice,
    private val log: (String) -> Unit,
) : BudsLink {
    override val label = "BLE"
    override val incoming = Channel<ByteArray>(Channel.UNLIMITED)

    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var pending = CompletableDeferred<Int>()
    private val writes = Mutex()
    private lateinit var writeTo: BluetoothGattCharacteristic

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                pending.complete(status)
            } else {
                pending.completeExceptionally(IOException("disconnected, status $status"))
                if (::writeTo.isInitialized) incoming.close()
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            pending.complete(status)
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            pending.complete(status)
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            pending.complete(status)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray,
        ) {
            incoming.trySend(value)
        }
    }

    override suspend fun open() {
        try {
            connect(device)
        } catch (e: IOException) {
            // The buds may use a different address for BLE than the paired one.
            log("BLE: paired address failed (${e.message}), scanning")
            gatt?.close()
            connect(scan() ?: throw IOException("no BLE signal from the buds found"))
        }
        val gatt = gatt ?: throw IOException("closed")

        check("service discovery") { gatt.discoverServices() }
        log("BLE services: " + gatt.services.joinToString { it.uuid.toString().take(8) })
        val control = gatt.getService(BudsUuids.CONTROL) ?: throw IOException("control service missing")
        val target = control.getCharacteristic(BudsUuids.CONTROL_WRITE) ?: throw IOException("write channel missing")

        // Replies were seen on a second service (FE2C), so listen to both.
        gatt.services
            .filter { it.uuid == BudsUuids.CONTROL || it.uuid.toString().startsWith("fe2c") }
            .flatMap { it.characteristics }
            .forEach { subscribe(gatt, it) }
        writeTo = target
    }

    private suspend fun connect(target: BluetoothDevice) {
        await("connect") {
            gatt = target.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            gatt != null
        }
    }

    private suspend fun subscribe(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        val value = when {
            characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 ->
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            characteristic.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0 ->
                BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            else -> return
        }
        val descriptor = characteristic.getDescriptor(CLIENT_CONFIG) ?: return
        gatt.setCharacteristicNotification(characteristic, true)
        val name = characteristic.uuid.toString().take(8)
        try {
            check("listen on $name") { gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS }
        } catch (e: IOException) {
            log("BLE: ${e.message}")
        }
    }

    override suspend fun write(bytes: ByteArray) = writes.withLock {
        val gatt = gatt ?: throw IOException("closed")
        check("write") {
            gatt.writeCharacteristic(
                writeTo, bytes, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE,
            ) == BluetoothStatusCodes.SUCCESS
        }
    }

    /** Android allows one BLE operation at a time, so each waits for its callback. */
    private suspend fun await(what: String, start: () -> Boolean): Int {
        val result = CompletableDeferred<Int>()
        pending = result
        if (!start()) throw IOException("$what could not start")
        return withTimeoutOrNull(OPERATION_TIMEOUT_MS) { result.await() } ?: throw IOException("$what timed out")
    }

    private suspend fun check(what: String, start: () -> Boolean) {
        val status = await(what, start)
        if (status != BluetoothGatt.GATT_SUCCESS) throw IOException("$what failed, status $status")
    }

    private suspend fun scan(): BluetoothDevice? {
        val scanner = context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner ?: return null
        val found = CompletableDeferred<BluetoothDevice>()
        val name = device.name
        val scanCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val record = result.scanRecord
                val offersControl = record?.serviceUuids?.any { it.uuid == BudsUuids.CONTROL } == true
                if (offersControl || (name != null && record?.deviceName == name)) found.complete(result.device)
            }
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, scanCallback)
        try {
            return withTimeoutOrNull(SCAN_TIMEOUT_MS) { found.await() }
        } finally {
            scanner.stopScan(scanCallback)
        }
    }

    override fun close() {
        gatt?.disconnect()
        gatt?.close()
        gatt = null
        incoming.close()
    }

    private companion object {
        val CLIENT_CONFIG: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        const val OPERATION_TIMEOUT_MS = 10_000L
        const val SCAN_TIMEOUT_MS = 8_000L
    }
}
