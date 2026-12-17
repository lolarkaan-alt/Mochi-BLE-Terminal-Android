
package id.mochi.bleterminal

import android.Manifest
import android.app.Activity
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.*
import java.nio.charset.StandardCharsets
import java.util.UUID

class MainActivity : Activity() {

    companion object {
        private const val REQUEST_PERMISSIONS = 100

        private val SERVICE_UUID = UUID.fromString(
            "12345678-1234-1234-1234-1234567890ab"
        )

        private val CHARACTERISTIC_UUID = UUID.fromString(
            "12345678-1234-1234-1234-1234567890ac"
        )
    }

    private val handler = Handler(Looper.getMainLooper())

    private var scanner: BluetoothLeScanner? = null
    private var gatt: BluetoothGatt? = null
    private var txCharacteristic: BluetoothGattCharacteristic? = null
    private var scanning = false

    private val discoveredDevices =
        linkedMapOf<String, BluetoothDevice>()

    private lateinit var status: TextView
    private lateinit var logView: TextView
    private lateinit var input: EditText
    private lateinit var deviceList: LinearLayout
    private lateinit var scanButton: Button
    private lateinit var disconnectButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        log("Mochi BLE Terminal V2 siap.")
        log("Tekan SCAN BLE untuk mencari perangkat.")
    }

    // =========================
    // USER INTERFACE
    // =========================

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setBackgroundColor(0xFFF5F6FA.toInt())
        }

        root.addView(TextView(this).apply {
            text = "MOCHI BLE TERMINAL"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(0xFF172033.toInt())
        }, matchWrap())

        root.addView(TextView(this).apply {
            text = "ESP32-C3 • Bluetooth LE • UTF-8"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(0xFF657085.toInt())
        }, matchWrap())

        status = TextView(this).apply {
            text = "Status: Belum terhubung"
            textSize = 16f
            setTextColor(0xFF9A5700.toInt())
            setPadding(0, dp(14), 0, dp(8))
        }
        root.addView(status, matchWrap())

        scanButton = Button(this).apply {
            text = "SCAN BLE"
            setOnClickListener {
                requestBlePermissions()
            }
        }
        root.addView(scanButton, matchWrap())

        disconnectButton = Button(this).apply {
            text = "DISCONNECT"
            isEnabled = false
            setOnClickListener { disconnect() }
        }
        root.addView(disconnectButton, matchWrap())

        root.addView(TextView(this).apply {
            text = "PERANGKAT DITEMUKAN"
            textSize = 16f
            setTextColor(0xFF172033.toInt())
            setPadding(0, dp(12), 0, dp(5))
        }, matchWrap())

        deviceList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        root.addView(
            ScrollView(this).apply {
                addView(deviceList)
            },
            LinearLayout.LayoutParams(-1, dp(150))
        )

        root.addView(TextView(this).apply {
            text = "Kirim perintah teks"
            textSize = 17f
            setTextColor(0xFF172033.toInt())
            setPadding(0, dp(12), 0, dp(5))
        }, matchWrap())

        input = EditText(this).apply {
            hint = "Contoh: happy"
            setSingleLine(true)
            textSize = 16f
        }
        root.addView(input, matchWrap())

        root.addView(Button(this).apply {
            text = "KIRIM TEKS"
            setOnClickListener { sendText() }
        }, matchWrap())

        root.addView(TextView(this).apply {
            text = "normal • happy • sad • angry • love • clock"
            textSize = 12f
            setTextColor(0xFF657085.toInt())
            setPadding(0, dp(4), 0, dp(10))
        }, matchWrap())

        root.addView(TextView(this).apply {
            text = "LOG KOMUNIKASI"
            textSize = 16f
            setTextColor(0xFF172033.toInt())
        }, matchWrap())

        logView = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFF263247.toInt())
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setBackgroundColor(0xFFE7EAF0.toInt())
        }

        root.addView(
            ScrollView(this).apply {
                addView(logView)
            },
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        setContentView(root)
    }

    // =========================
    // PERMISSIONS
    // =========================

    private fun requestBlePermissions() {
        val permissions = if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        val missing = permissions.filter {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isNotEmpty()) {
            requestPermissions(
                missing.toTypedArray(),
                REQUEST_PERMISSIONS
            )
        } else {
            startScan()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode, permissions, grantResults
        )

        if (requestCode == REQUEST_PERMISSIONS) {
            if (
                grantResults.isNotEmpty() &&
                grantResults.all {
                    it == PackageManager.PERMISSION_GRANTED
                }
            ) {
                startScan()
            } else {
                log("Izin Bluetooth belum diberikan.")
            }
        }
    }

    // =========================
    // BLE SCANNER V2
    // =========================

    private fun startScan() {
        try {
            val manager =
                getSystemService(Context.BLUETOOTH_SERVICE)
                    as BluetoothManager

            val adapter = manager.adapter

            if (adapter == null || !adapter.isEnabled) {
                log("Bluetooth HP belum aktif.")
                return
            }

            scanner = adapter.bluetoothLeScanner

            if (scanner == null) {
                log("BLE scanner tidak tersedia.")
                return
            }

            if (scanning) {
                stopScan()
            }

            discoveredDevices.clear()
            deviceList.removeAllViews()

            scanning = true
            scanButton.isEnabled = false

            status.text = "Status: Memindai semua perangkat BLE..."
            log("Memulai scan tanpa filter nama.")

            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()

            scanner?.startScan(null, settings, scanCallback)

            handler.postDelayed({
                if (scanning) {
                    stopScan()
                    status.text =
                        "Status: Scan selesai (${discoveredDevices.size} perangkat)"
                    log("Scan selesai.")
                }
            }, 15000)

        } catch (e: SecurityException) {
            log("Izin scan ditolak: ${e.message}")
            stopScan()
        } catch (e: Exception) {
            log("Gagal memulai scan: ${e.message}")
            stopScan()
        }
    }

    private val scanCallback = object : ScanCallback() {

        override fun onScanResult(
            callbackType: Int,
            result: ScanResult
        ) {
            runOnUiThread {
                try {
                    val device = result.device
                    val address = device.address ?: return@runOnUiThread

                    val advertisedName =
                        result.scanRecord?.deviceName

                    val deviceName = advertisedName
                        ?: try {
                            device.name
                        } catch (_: SecurityException) {
                            null
                        }
                        ?: "N/A"

                    if (!discoveredDevices.containsKey(address)) {
                        discoveredDevices[address] = device

                        addDeviceToList(
                            deviceName,
                            address,
                            device
                        )

                        log("Ditemukan: $deviceName [$address]")
                    }

                    val advertisedServices =
                        result.scanRecord?.serviceUuids
                            ?.map { it.uuid }

                    if (advertisedServices?.contains(SERVICE_UUID) == true) {
                        log("Service UUID Mochi terdeteksi!")
                    }

                } catch (e: Exception) {
                    log("Kesalahan membaca scan: ${e.message}")
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            runOnUiThread {
                stopScan()
                status.text = "Status: Scan gagal"
                log("Scan gagal. Kode: $errorCode")
            }
        }
    }

    private fun addDeviceToList(
        name: String,
        address: String,
        device: BluetoothDevice
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(5), dp(8), dp(5))
            setBackgroundColor(0xFFE7EAF0.toInt())
        }

        row.addView(TextView(this).apply {
            text = name
            textSize = 15f
            setTextColor(0xFF172033.toInt())
        })

        row.addView(TextView(this).apply {
            text = address
            textSize = 11f
            setTextColor(0xFF657085.toInt())
        })

        row.addView(Button(this).apply {
            text = "CONNECT"
            setOnClickListener {
                stopScan()
                connect(device, name, address)
            }
        })

        deviceList.addView(
            row,
            LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(5)
            }
        )
    }

    private fun stopScan() {
        try {
            scanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }

        scanning = false

        if (::scanButton.isInitialized) {
            scanButton.isEnabled = true
        }
    }

    // =========================
    // BLE CONNECTION
    // =========================

    private fun connect(
        device: BluetoothDevice,
        name: String,
        address: String
    ) {
        try {
            gatt?.close()
            txCharacteristic = null

            status.text = "Status: Menghubungkan..."
            log("Menghubungkan ke $name [$address]")

            gatt = device.connectGatt(
                this,
                false,
                gattCallback
            )

        } catch (e: Exception) {
            log("Gagal connect: ${e.message}")
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(
            bluetoothGatt: BluetoothGatt,
            statusCode: Int,
            newState: Int
        ) {
            if (
                statusCode == BluetoothGatt.GATT_SUCCESS &&
                newState == BluetoothProfile.STATE_CONNECTED
            ) {
                runOnUiThread {
                    status.text = "Status: Terhubung, mencari service..."
                    disconnectButton.isEnabled = true
                    log("BLE terhubung.")
                    log("Mencari service Mochi...")
                }

                try {
                    bluetoothGatt.discoverServices()
                } catch (e: Exception) {
                    runOnUiThread {
                        log("Discover service gagal: ${e.message}")
                    }
                }

            } else if (
                newState == BluetoothProfile.STATE_DISCONNECTED
            ) {
                txCharacteristic = null

                runOnUiThread {
                    status.text = "Status: Terputus"
                    disconnectButton.isEnabled = false
                    log("Koneksi terputus. Status: $statusCode")
                }

                bluetoothGatt.close()

                if (gatt === bluetoothGatt) {
                    gatt = null
                }
            }
        }

        override fun onServicesDiscovered(
            bluetoothGatt: BluetoothGatt,
            statusCode: Int
        ) {
            val service = bluetoothGatt.getService(SERVICE_UUID)
            val characteristic =
                service?.getCharacteristic(CHARACTERISTIC_UUID)

            runOnUiThread {
                if (
                    statusCode == BluetoothGatt.GATT_SUCCESS &&
                    characteristic != null
                ) {
                    txCharacteristic = characteristic
                    status.text = "Status: Mochi siap menerima teks"
                    log("Service Mochi ditemukan.")
                    log("Characteristic ditemukan.")
                    log("Koneksi siap digunakan.")
                } else {
                    status.text = "Status: Service Mochi tidak ditemukan"
                    log("UUID service/characteristic tidak ditemukan.")
                }
            }
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicWrite(
            bluetoothGatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            statusCode: Int
        ) {
            runOnUiThread {
                log(
                    if (statusCode == BluetoothGatt.GATT_SUCCESS)
                        "TX berhasil."
                    else
                        "TX gagal: $statusCode"
                )
            }
        }
    }

    // =========================
    // SEND UTF-8 TEXT
    // =========================

    @Suppress("DEPRECATION")
    private fun sendText() {
        val command = input.text.toString()

        if (command.isBlank()) {
            log("Kolom teks masih kosong.")
            return
        }

        val connection = gatt
        val characteristic = txCharacteristic

        if (connection == null || characteristic == null) {
            log("Belum terhubung ke Mochi.")
            return
        }

        try {
            val bytes = command.toByteArray(StandardCharsets.UTF_8)

            val properties = characteristic.properties

            val writeType = when {
                properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0 ->
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT

                properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0 ->
                    BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE

                else -> {
                    log("Characteristic tidak mendukung WRITE.")
                    return
                }
            }

            val queued = if (Build.VERSION.SDK_INT >= 33) {
                connection.writeCharacteristic(
                    characteristic,
                    bytes,
                    writeType
                ) == BluetoothStatusCodes.SUCCESS
            } else {
                characteristic.writeType = writeType
                characteristic.value = bytes
                connection.writeCharacteristic(characteristic)
            }

            log(
                if (queued) {
                    "TX: $command (${bytes.size} byte UTF-8)"
                } else {
                    "Perintah gagal masuk antrean BLE."
                }
            )

        } catch (e: Exception) {
            log("Gagal mengirim: ${e.message}")
        }
    }

    // =========================
    // DISCONNECT
    // =========================

    private fun disconnect() {
        try {
            gatt?.disconnect()
            gatt?.close()
        } catch (_: Exception) {
        }

        gatt = null
        txCharacteristic = null

        status.text = "Status: Terputus"
        disconnectButton.isEnabled = false
        log("Koneksi diputus.")
    }

    // =========================
    // HELPERS
    // =========================

    private fun log(message: String) {
        if (!::logView.isInitialized) return

        logView.append(
            (if (logView.text.isEmpty()) "" else "\n") + message
        )
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun matchWrap(): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(-1, -2)
    }

    override fun onDestroy() {
        stopScan()

        try {
            gatt?.close()
        } catch (_: Exception) {
        }

        gatt = null
        super.onDestroy()
    }
}
