package id.mochi.bleterminal

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.nio.charset.StandardCharsets
import java.util.UUID

class MainActivity : Activity() {

    companion object {
        private const val REQUEST_PERMISSIONS = 100
        private const val SCAN_DURATION_MS = 15000L
        private const val RECONNECT_DELAY_MS = 700L

        private val SERVICE_UUID: UUID = UUID.fromString(
            "12345678-1234-1234-1234-1234567890ab"
        )
        private val CHARACTERISTIC_UUID: UUID = UUID.fromString(
            "12345678-1234-1234-1234-1234567890ac"
        )
    }

    private val handler = Handler(Looper.getMainLooper())

    private var scanner: BluetoothLeScanner? = null
    private var gatt: BluetoothGatt? = null
    private var txCharacteristic: BluetoothGattCharacteristic? = null
    private var scanning = false
    private var connecting = false
    private var disconnecting = false

    private val discoveredDevices = linkedMapOf<String, BluetoothDevice>()

    private lateinit var status: TextView
    private lateinit var logView: TextView
    private lateinit var input: EditText
    private lateinit var deviceList: LinearLayout
    private lateinit var scanButton: Button
    private lateinit var disconnectButton: Button

    private val stopScanTask = Runnable {
        if (scanning) {
            stopScan()
            status.text = "Status: Scan selesai (${discoveredDevices.size} perangkat)"
            log("Scan selesai.")
        }
    }

    private val finishDisconnectTask = Runnable {
        val oldGatt = gatt
        if (disconnecting && oldGatt != null) {
            closeGatt(oldGatt)
            if (gatt === oldGatt) gatt = null
            disconnecting = false
            connecting = false
            txCharacteristic = null
            status.text = "Status: Terputus"
            disconnectButton.isEnabled = false
            log("Sesi GATT ditutup.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        log("Mochi BLE Terminal V3 siap.")
        log("Tekan SCAN BLE untuk mencari perangkat.")
    }

    // -------------------------
    // USER INTERFACE
    // -------------------------

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setBackgroundColor(0xFFF5F6FA.toInt())
        }

        root.addView(TextView(this).apply {
            text = "MOCHI BLE TERMINAL V3"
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
            setOnClickListener { requestBlePermissions() }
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
            ScrollView(this).apply { addView(deviceList) },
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

        val commandButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        commandButtons.addView(Button(this).apply {
            text = "KIRIM TEKS"
            setOnClickListener { sendText() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        commandButtons.addView(Button(this).apply {
            text = "HAPUS"
            setOnClickListener {
                input.text.clear()
                input.requestFocus()
                log("Kolom perintah dibersihkan.")
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(commandButtons, matchWrap())

        root.addView(TextView(this).apply {
            text = "normal • happy • sad • angry • love • clock • time=HH:MM:SS"
            textSize = 12f
            setTextColor(0xFF657085.toInt())
            setPadding(0, dp(4), 0, dp(10))
        }, matchWrap())

        val logHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        logHeader.addView(TextView(this).apply {
            text = "LOG KOMUNIKASI"
            textSize = 16f
            setTextColor(0xFF172033.toInt())
        }, LinearLayout.LayoutParams(0, -2, 1f))
        logHeader.addView(Button(this).apply {
            text = "CLEAR LOG"
            setOnClickListener { logView.text = "" }
        })
        root.addView(logHeader, matchWrap())

        logView = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFF263247.toInt())
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setBackgroundColor(0xFFE7EAF0.toInt())
        }
        root.addView(
            ScrollView(this).apply { addView(logView) },
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        setContentView(root)
    }

    // -------------------------
    // BLUETOOTH PERMISSIONS
    // -------------------------

    private fun requestBlePermissions() {
        val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        val missing = required.filter {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), REQUEST_PERMISSIONS)
        } else {
            startScan()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_PERMISSIONS) {
            if (grantResults.isNotEmpty() &&
                grantResults.all { it == PackageManager.PERMISSION_GRANTED }
            ) {
                startScan()
            } else {
                log("Izin Bluetooth belum diberikan.")
            }
        }
    }

    // -------------------------
    // BLE SCANNING
    // -------------------------

    private fun startScan() {
        try {
            val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
            val adapter: BluetoothAdapter? = manager.adapter

            if (adapter == null || !adapter.isEnabled) {
                log("Bluetooth HP belum aktif.")
                return
            }

            scanner = adapter.bluetoothLeScanner
            if (scanner == null) {
                log("BLE scanner tidak tersedia.")
                return
            }

            if (scanning) stopScan()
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
            handler.removeCallbacks(stopScanTask)
            handler.postDelayed(stopScanTask, SCAN_DURATION_MS)
        } catch (e: SecurityException) {
            log("Izin scan ditolak: ${e.message}")
            stopScan()
        } catch (e: Exception) {
            log("Gagal memulai scan: ${e.message}")
            stopScan()
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            runOnUiThread {
                try {
                    val device = result.device
                    val address = device.address ?: return@runOnUiThread
                    val deviceName = result.scanRecord?.deviceName
                        ?: try { device.name } catch (_: SecurityException) { null }
                        ?: "N/A"

                    if (!discoveredDevices.containsKey(address)) {
                        discoveredDevices[address] = device
                        addDeviceToList(deviceName, address, device)
                        log("Ditemukan: $deviceName [$address]")
                    }

                    val advertisedServices = result.scanRecord?.serviceUuids?.map { it.uuid }
                    if (advertisedServices?.contains(SERVICE_UUID) == true) {
                        log("Service UUID Mochi terdeteksi.")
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

    private fun addDeviceToList(name: String, address: String, device: BluetoothDevice) {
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
        deviceList.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(5)
        })
    }

    private fun stopScan() {
        handler.removeCallbacks(stopScanTask)
        try {
            scanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
        scanning = false
        if (::scanButton.isInitialized) scanButton.isEnabled = true
    }

    // -------------------------
    // GATT CONNECTION MANAGEMENT
    // -------------------------

    private fun connect(device: BluetoothDevice, name: String, address: String) {
        if (connecting) {
            log("Koneksi sedang diproses. Tunggu sebentar.")
            return
        }

        handler.removeCallbacks(finishDisconnectTask)
        connecting = true
        disconnecting = false
        txCharacteristic = null
        disconnectButton.isEnabled = false
        status.text = "Status: Menyiapkan koneksi..."
        log("Menyiapkan koneksi ke $name [$address]")

        // Lepas sesi lama sepenuhnya sebelum memulai sesi GATT baru.
        val previousGatt = gatt
        gatt = null
        if (previousGatt != null) {
            closeGatt(previousGatt)
        }

        handler.postDelayed({
            try {
                val newGatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    device.connectGatt(
                        this,
                        false,
                        gattCallback,
                        BluetoothDevice.TRANSPORT_LE
                    )
                } else {
                    @Suppress("DEPRECATION")
                    device.connectGatt(this, false, gattCallback)
                }

                if (newGatt == null) {
                    connecting = false
                    status.text = "Status: Gagal memulai koneksi"
                    log("Android tidak dapat membuat sesi GATT.")
                } else {
                    gatt = newGatt
                    status.text = "Status: Menghubungkan..."
                    log("Permintaan koneksi BLE dikirim.")
                }
            } catch (e: SecurityException) {
                connecting = false
                status.text = "Status: Izin Bluetooth bermasalah"
                log("Izin koneksi ditolak: ${e.message}")
            } catch (e: Exception) {
                connecting = false
                status.text = "Status: Gagal menghubungkan"
                log("Gagal connect: ${e.message}")
            }
        }, RECONNECT_DELAY_MS)
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(
            bluetoothGatt: BluetoothGatt,
            statusCode: Int,
            newState: Int
        ) {
            // Abaikan callback dari koneksi lama.
            if (bluetoothGatt !== gatt) {
                closeGatt(bluetoothGatt)
                return
            }

            if (statusCode == BluetoothGatt.GATT_SUCCESS &&
                newState == BluetoothProfile.STATE_CONNECTED
            ) {
                runOnUiThread {
                    connecting = false
                    disconnecting = false
                    status.text = "Status: Terhubung, mencari service..."
                    disconnectButton.isEnabled = true
                    log("BLE terhubung.")
                    log("Mencari service Mochi...")
                }
                try {
                    val started = bluetoothGatt.discoverServices()
                    if (!started) {
                        runOnUiThread { log("Permintaan pencarian service gagal dimulai.") }
                    }
                } catch (e: Exception) {
                    runOnUiThread { log("Discover service gagal: ${e.message}") }
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                runOnUiThread {
                    connecting = false
                    disconnecting = false
                    txCharacteristic = null
                    status.text = "Status: Terputus"
                    disconnectButton.isEnabled = false
                    log("Koneksi terputus. Status BLE: $statusCode")
                }
                closeGatt(bluetoothGatt)
                if (gatt === bluetoothGatt) gatt = null
            } else if (statusCode != BluetoothGatt.GATT_SUCCESS) {
                runOnUiThread {
                    connecting = false
                    txCharacteristic = null
                    status.text = "Status: Koneksi gagal ($statusCode)"
                    disconnectButton.isEnabled = false
                    log("Koneksi gagal. Status BLE: $statusCode")
                }
                closeGatt(bluetoothGatt)
                if (gatt === bluetoothGatt) gatt = null
            }
        }

        override fun onServicesDiscovered(bluetoothGatt: BluetoothGatt, statusCode: Int) {
            if (bluetoothGatt !== gatt) return

            val service = if (statusCode == BluetoothGatt.GATT_SUCCESS) {
                bluetoothGatt.getService(SERVICE_UUID)
            } else null
            val characteristic = service?.getCharacteristic(CHARACTERISTIC_UUID)

            runOnUiThread {
                if (characteristic != null) {
                    txCharacteristic = characteristic
                    status.text = "Status: Mochi siap menerima teks"
                    log("Service Mochi ditemukan.")
                    log("Characteristic ditemukan.")
                    log("Koneksi siap digunakan.")
                } else {
                    txCharacteristic = null
                    status.text = "Status: Service Mochi tidak ditemukan"
                    log("UUID service/characteristic tidak ditemukan. Status: $statusCode")
                }
            }
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicWrite(
            bluetoothGatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            statusCode: Int
        ) {
            if (bluetoothGatt !== gatt) return
            runOnUiThread {
                log(
                    if (statusCode == BluetoothGatt.GATT_SUCCESS) {
                        "TX berhasil dikirim ke GATT."
                    } else {
                        "TX gagal: $statusCode"
                    }
                )
            }
        }
    }

    private fun closeGatt(connection: BluetoothGatt) {
        try {
            connection.disconnect()
        } catch (_: Exception) {
        }
        try {
            connection.close()
        } catch (_: Exception) {
        }
    }

    // -------------------------
    // SEND UTF-8 COMMAND
    // -------------------------

    @Suppress("DEPRECATION")
    private fun sendText() {
        val command = input.text.toString().trim()
        if (command.isBlank()) {
            log("Kolom teks masih kosong.")
            return
        }

        val connection = gatt
        val characteristic = txCharacteristic
        if (connection == null || characteristic == null) {
            log("Belum terhubung atau service Mochi belum siap.")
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

            val accepted = if (Build.VERSION.SDK_INT >= 33) {
                connection.writeCharacteristic(characteristic, bytes, writeType) ==
                    BluetoothStatusCodes.SUCCESS
            } else {
                characteristic.writeType = writeType
                characteristic.value = bytes
                connection.writeCharacteristic(characteristic)
            }

            if (accepted) {
                log("TX masuk antrean: $command (${bytes.size} byte UTF-8)")
                input.text.clear()
                input.requestFocus()
            } else {
                log("Perintah gagal masuk antrean BLE. Teks tetap disimpan.")
            }
        } catch (e: SecurityException) {
            log("Izin Bluetooth ditolak saat mengirim: ${e.message}")
        } catch (e: Exception) {
            log("Gagal mengirim: ${e.message}")
        }
    }

    // -------------------------
    // DISCONNECT
    // -------------------------

    private fun disconnect() {
        val currentGatt = gatt
        txCharacteristic = null
        disconnectButton.isEnabled = false

        if (currentGatt == null) {
            connecting = false
            disconnecting = false
            status.text = "Status: Terputus"
            log("Tidak ada koneksi aktif.")
            return
        }

        disconnecting = true
        status.text = "Status: Memutus koneksi..."
        log("Meminta pemutusan koneksi...")
        handler.removeCallbacks(finishDisconnectTask)

        try {
            currentGatt.disconnect()
            // Fallback jika callback DISCONNECTED tidak datang.
            handler.postDelayed(finishDisconnectTask, 1800L)
        } catch (e: Exception) {
            closeGatt(currentGatt)
            if (gatt === currentGatt) gatt = null
            connecting = false
            disconnecting = false
            status.text = "Status: Terputus"
            log("Koneksi ditutup setelah error: ${e.message}")
        }
    }

    // -------------------------
    // HELPERS / LIFECYCLE
    // -------------------------

    private fun log(message: String) {
        if (!::logView.isInitialized) return
        logView.append((if (logView.text.isEmpty()) "" else "\n") + message)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun matchWrap(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(-1, -2)

    override fun onDestroy() {
        stopScan()
        handler.removeCallbacks(finishDisconnectTask)
        val oldGatt = gatt
        gatt = null
        txCharacteristic = null
        connecting = false
        disconnecting = false
        if (oldGatt != null) closeGatt(oldGatt)
        super.onDestroy()
    }
}
