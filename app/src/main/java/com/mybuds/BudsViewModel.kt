package com.mybuds

import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mybuds.link.BudsLink
import com.mybuds.link.BudsUuids
import com.mybuds.link.GattLink
import com.mybuds.link.RfcommLink
import com.mybuds.protocol.Battery
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.LocalTime
import java.time.format.DateTimeFormatter

enum class Heard(val label: String) {
    ANC("ANC"), TRANSPARENCY("Transparency"), OFF("Off"), NO_CHANGE("No change")
}

data class PairedDevice(val address: String, val name: String)

data class ScreenState(
    val bluetoothOn: Boolean = true,
    val devices: List<PairedDevice> = emptyList(),
    val selected: PairedDevice? = null,
    val buds: BudsState = BudsState(),
    val lastSent: Int? = null,
    val heard: Map<Int, Heard> = emptyMap(),
    val log: List<String> = emptyList(),
) {
    val battery: Battery? get() = buds.battery
}

@SuppressLint("MissingPermission") // The screen asks for permission before calling in.
class BudsViewModel(private val app: Application) : AndroidViewModel(app) {
    private val local = MutableStateFlow(ScreenState())
    private val session = BudsSession(viewModelScope, ::log)
    private val clock = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    private var paired: List<BluetoothDevice> = emptyList()

    val state: StateFlow<ScreenState> = combine(local, session.state) { screen, buds -> screen.copy(buds = buds) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ScreenState())

    fun refreshDevices() {
        val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
        val on = adapter?.isEnabled == true
        paired = if (on) adapter.bondedDevices.toList() else emptyList()
        val devices = paired.map { PairedDevice(it.address, it.alias ?: it.name ?: "Unnamed device") }
            .sortedWith(compareByDescending<PairedDevice> { it.looksLikeBuds() }.thenBy { it.name })
        local.update { old ->
            val kept = devices.find { it.address == old.selected?.address }
            old.copy(
                bluetoothOn = on,
                devices = devices,
                selected = kept ?: devices.singleOrNull { it.looksLikeBuds() },
            )
        }
    }

    fun select(device: PairedDevice?) {
        session.disconnect()
        local.update { it.copy(selected = device, lastSent = null, heard = emptyMap()) }
    }

    fun connect() {
        val device = paired.find { it.address == local.value.selected?.address } ?: return
        val offered = device.uuids.orEmpty().map { it.uuid }
        log("Mybuds ${BuildConfig.VERSION_NAME}, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
        log("Buds model: ${device.name}")
        log("Services offered: ${offered.joinToString().ifEmpty { "none listed" }}")

        // Services the buds list come first; the rest are still worth a try.
        val serial = listOf(
            BudsUuids.CONTROL to "Classic, control channel",
            BudsUuids.SERIAL to "Classic, serial port",
            BudsUuids.VENDOR_SERIAL to "Classic, vendor port",
        ).sortedByDescending { it.first in offered }
        val links = serial.map { (uuid, label) ->
            { RfcommLink(device, uuid, label, viewModelScope) as BudsLink }
        } + { GattLink(app, device, ::log) }
        session.connect(links)
    }

    fun disconnect() = session.disconnect()

    fun sendMode(code: Int) {
        local.update { it.copy(lastSent = code) }
        session.setMode(code)
    }

    fun recordHeard(code: Int, heard: Heard) {
        local.update { it.copy(heard = it.heard + (code to heard)) }
        log("HEARD code %02X = %s".format(code, heard.label))
    }

    override fun onCleared() = session.disconnect()

    private fun log(line: String) {
        val stamped = "${LocalTime.now().format(clock)}  $line"
        local.update { it.copy(log = (it.log + stamped).takeLast(MAX_LOG)) }
    }

    private fun PairedDevice.looksLikeBuds() = name.contains("buds", ignoreCase = true)

    private companion object {
        const val MAX_LOG = 1_000
    }
}
