package dev.hermeskotlin.android.wear3

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.util.Log
import dev.hermeskotlin.wearlink.Wear3PendantUuids
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/** What the pendant tells the phone, from Android's Bluetooth thread. */
internal interface Wear3PendantEvents {
    fun connected(connected: Boolean)
    fun codec(id: Int)
    fun audio(bytes: ByteArray)
    fun button(bytes: ByteArray)
    fun battery(bytes: ByteArray)
}

/**
 * The Bluetooth LE link to one pendant (R3-36-1): connects (and reconnects when it comes back in range), turns on the
 * audio, button and battery notifications, reads the codec, and writes text and status to its screen one write at a
 * time. Bluetooth permission is checked by whoever starts it ([Wear3PendantService]).
 */
@SuppressLint("MissingPermission")
internal class Wear3PendantLink(private val context: Context, private val address: String, private val events: Wear3PendantEvents) {
    private var gatt: BluetoothGatt? = null
    private val setup = ArrayDeque<() -> Boolean>()
    private val writes = Mutex()
    @Volatile private var writing: CompletableDeferred<Boolean>? = null
    @Volatile private var mtu = 23

    /** The most a write to the pendant's screen carries. */
    val writeBytes: Int get() = (mtu - 3).coerceAtLeast(20)

    fun open() {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        val device: BluetoothDevice = runCatching { adapter.getRemoteDevice(address) }.getOrNull() ?: return
        gatt = device.connectGatt(context, true, callback, BluetoothDevice.TRANSPORT_LE)
    }

    fun close() {
        gatt?.let {
            runCatching { it.disconnect() }
            runCatching { it.close() }
        }
        gatt = null
        events.connected(false)
    }

    /** Writes [value] to the pendant's text characteristic; false when there's none or it didn't go. */
    suspend fun write(value: ByteArray): Boolean = writes.withLock {
        val link = gatt ?: return false
        val characteristic = link.getService(uuid(Wear3PendantUuids.HERMES_SERVICE))?.getCharacteristic(uuid(Wear3PendantUuids.TEXT_RX)) ?: return false
        val done = CompletableDeferred<Boolean>()
        writing = done
        val started = if (Build.VERSION.SDK_INT >= 33) {
            link.writeCharacteristic(characteristic, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            characteristic.value = value
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            @Suppress("DEPRECATION")
            link.writeCharacteristic(characteristic)
        }
        if (!started) return false
        withTimeoutOrNull(WRITE_MS) { done.await() } ?: false
    }

    /** Whether the pendant has Hermes Buddy's screen at all (an Omi pendant has none). */
    val hasScreen: Boolean get() = gatt?.getService(uuid(Wear3PendantUuids.HERMES_SERVICE)) != null

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                Log.d(TAG, "Pendant connected")
                gatt.requestMtu(WANTED_MTU)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                Log.d(TAG, "Pendant disconnected ($status)")
                events.connected(false)
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) this@Wear3PendantLink.mtu = mtu
            gatt.discoverServices()
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) return
            setup.clear()
            // One request at a time: Android's GATT takes the next once the last has answered.
            characteristic(gatt, Wear3PendantUuids.AUDIO_SERVICE, Wear3PendantUuids.AUDIO_CODEC)?.let { c -> setup.add { gatt.readCharacteristic(c) } }
            for ((service, id) in NOTIFIED) characteristic(gatt, service, id)?.let { c -> setup.add { notify(gatt, c) } }
            characteristic(gatt, Wear3PendantUuids.BATTERY_SERVICE, Wear3PendantUuids.BATTERY_LEVEL)?.let { c -> setup.add { gatt.readCharacteristic(c) } }
            next()
            events.connected(true)
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            @Suppress("DEPRECATION")
            read(characteristic, characteristic.value ?: ByteArray(0))
            next()
        }

        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            read(characteristic, value)
            next()
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            next()
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            changed(characteristic, characteristic.value ?: return)
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            changed(characteristic, value)
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            writing?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }
    }

    private fun next() {
        while (setup.isNotEmpty()) {
            if (setup.removeFirst()()) return
        }
    }

    private fun read(characteristic: BluetoothGattCharacteristic, value: ByteArray) {
        when (characteristic.uuid) {
            uuid(Wear3PendantUuids.AUDIO_CODEC) -> value.firstOrNull()?.let { events.codec(it.toInt() and 0xFF) }
            uuid(Wear3PendantUuids.BATTERY_LEVEL) -> events.battery(value)
        }
    }

    private fun changed(characteristic: BluetoothGattCharacteristic, value: ByteArray) {
        when (characteristic.uuid) {
            uuid(Wear3PendantUuids.AUDIO_DATA) -> events.audio(value)
            uuid(Wear3PendantUuids.BUTTON_TRIGGER) -> events.button(value)
            uuid(Wear3PendantUuids.BATTERY_LEVEL) -> events.battery(value)
        }
    }

    private fun notify(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic): Boolean {
        gatt.setCharacteristicNotification(characteristic, true)
        val descriptor = characteristic.getDescriptor(uuid(Wear3PendantUuids.CLIENT_CONFIG)) ?: return false
        return if (Build.VERSION.SDK_INT >= 33) {
            gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            gatt.writeDescriptor(descriptor)
        }
    }

    private fun characteristic(gatt: BluetoothGatt, service: String, id: String): BluetoothGattCharacteristic? =
        gatt.getService(uuid(service))?.getCharacteristic(uuid(id))

    private companion object {
        const val TAG = "Wear3Pendant"
        const val WANTED_MTU = 247
        const val WRITE_MS = 3_000L

        val NOTIFIED = listOf(
            Wear3PendantUuids.AUDIO_SERVICE to Wear3PendantUuids.AUDIO_DATA,
            Wear3PendantUuids.BUTTON_SERVICE to Wear3PendantUuids.BUTTON_TRIGGER,
            Wear3PendantUuids.BATTERY_SERVICE to Wear3PendantUuids.BATTERY_LEVEL,
        )

        fun uuid(value: String): UUID = UUID.fromString(value)
    }
}
