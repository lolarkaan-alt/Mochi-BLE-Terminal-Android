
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
import android.view.ViewGroup
import android.widget.*
import java.nio.charset.StandardCharsets
import java.util.UUID

class MainActivity : Activity() {

    companion object {
        private const val DEVICE_NAME = "MOCHI_ROBOT"

        private val SERVICE_UUID = UUID.fromString(
            "12345678-1234-1234-1234-1234567890ab"
        )

        private val CHARACTERISTIC_UUID = UUID.fromString(
            "12345678-1234-1234-1234-1234567890ac"
        )

        private const val REQUEST_PERMISSIONS = 100
    }

    private val handler = Handler(Looper.getMainLooper())

    private var scanner: BluetoothLeScanner? = null
    private var gatt: BluetoothGatt? = null
    private var txCharacteristic: BluetoothGattCharacteristic? = null
    private var scanning = false

    private lateinit var status: TextView
    private lateinit var logView: TextView
    private lateinit var input: EditText
    private lateinit var scanButton: Button
    private lateinit var disconnectButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        buildUi()
        log("Mochi BLE Terminal siap.")
        log("Tekan SCAN BLE untuk mencari Mochi.")
    }

    // =========================
    // USER INTERFACE
    // =========================

    private fun buildUi() {

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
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
            setPadding(0, dp(18), 0, dp(10))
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
            setOnClickListener {
                disconnect()
            }
        }

        root.addView(disconnectButton, matchWrap())

        root.addView(TextView(this).apply {
            text = "Kirim perintah teks"
            textSize = 17f
            setTextColor(0xFF172033.toInt())
            setPadding(0, dp(16), 0, dp(6))
        }, matchWrap())

        input = EditText(this).apply {
            hint = "Contoh: happy"
            setSingleLine(true)
            textSize = 16f
        }

        root.addView(input, matchWrap())

        root.addView(Button(this).apply {
            text = "KIRIM TEKS"
            setOnClickListener {
                sendText()
            }
        }, matchWrap())

        root.addView(TextView(this).apply {
            text = "normal • happy • sad • angry • love • clock"
            textSize = 12f
            setTextColor(0xFF657085.toInt())
            setPadding(0, dp(4), 0, dp(12))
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
    // BLUETOOTH PERMISSIONS
    // =========================

    private fun requestBlePermissions() {

        val permissions = if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION
            )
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
        code: Int,
        permissions: Array<out String>,
        results: IntArray
    ) {
        super.onRequestPermissionsResult(code, permissions, results)

        if (code == REQUEST_PERMISSIONS) {
            if (
                results.isNotEmpty() &&
                results.all { it == PackageManager.PERMISSION_GRANTED }
            ) {
                startScan()
            } else {
                log("Izin Bluetooth belum diberikan.")
            }
        }
    }

    // =========================
    // BLE SCANNING
    // =========================

    private fun startScan() {

        try {
            val manager =
                getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager

            val adapter = manager.adapter

            if (adapter == null || !adapter.isEnabled) {
                log("Bluetooth HP belum aktif atau tidak tersedia.")
                return
            }

            scanner = adapter.bluetoothLeScanner

            if (scanner == null || scanning) return

            scanning = true
            scanButton.isEnabled = false

            status.text = "Status: Mencari $DEVICE_NAME..."

            log("Memulai BLE scan...")

            scanner?.startScan(scanCallback)

            handler.postDelayed({
                if (scanning) {
                    stopScan()
                    status.text = "Status: Perangkat tidak ditemukan"
                    log("Scan selesai. Pastikan Mochi menyala.")
                }
            }, 12000)

        } catch (e: SecurityException) {
            log("Izin scan ditolak: ${e.message}")
            stopScan()

        } catch (e: Exception) {
            log("Gagal scan: ${e.message}")
            stopScan()
        }
    }

    private val scanCallback = object : ScanCallback() {

        override fun onScanResult(
            callbackType: Int,
            result: ScanResult
        ) {

            val name = try {
                result.device.name ?: result.scanRecord?.deviceName
            } catch (_: SecurityException) {
                null
            }

            if (name == DEVICE_NAME) {
                runOnUiThread {
                    stopScan()

                    status.text = "Status: Menghubungkan..."

                    log("Ditemukan $DEVICE_NAME.")
                    log("Menghubungkan ke Mochi...")

                    connect(result.device)
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            runOnUiThread {
                stopScan()
                log("Scan gagal. Kode: $errorCode")
            }
        }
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

    private fun connect(device: BluetoothDevice) {

        try {
            gatt?.close()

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
            g: BluetoothGatt,
            statusCode: Int,
            newState: Int
        ) {

            runOnUiThread {

                if (
                    statusCode == BluetoothGatt.GATT_SUCCESS &&
                    newState == BluetoothProfile.STATE_CONNECTED
                ) {

                    status.text = "Status: Terhubung ke MOCHI_ROBOT"

                    disconnectButton.isEnabled = true

                    log("Terhubung ke Mochi.")
                    log("Mencari service BLE...")

                    try {
                        g.discoverServices()
                    } catch (e: Exception) {
                        log("Discover service gagal: ${e.message}")
                    }

                } else {

                    txCharacteristic = null

                    status.text = "Status: Terputus"
                    disconnectButton.isEnabled = false

                    log("Koneksi terputus. Status: $statusCode")

                    g.close()

                    if (gatt === g) {
                        gatt = null
                    }
                }
            }
        }

        override fun onServicesDiscovered(
            g: BluetoothGatt,
            statusCode: Int
        ) {

            val characteristic =
                g.getService(SERVICE_UUID)
                    ?.getCharacteristic(CHARACTERISTIC_UUID)

            runOnUiThread {

                if (
                    statusCode == BluetoothGatt.GATT_SUCCESS &&
                    characteristic != null
                ) {

                    txCharacteristic = characteristic

                    status.text = "Status: Siap mengirim teks"

                    log("Service ditemukan.")
                    log("Characteristic ditemukan.")
                    log("Mochi siap menerima perintah.")

                } else {

                    status.text = "Status: Service tidak ditemukan"

                    log("UUID service/characteristic tidak ditemukan.")
                }
            }
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicWrite(
            g: BluetoothGatt,
            c: BluetoothGattCharacteristic,
            statusCode: Int
        ) {

            runOnUiThread {
                log(
                    if (statusCode == BluetoothGatt.GATT_SUCCESS)
                        "TX berhasil dikirim."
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

        val bytes = command.toByteArray(StandardCharsets.UTF_8)

        try {

            val queued = if (Build.VERSION.SDK_INT >= 33) {

                connection.writeCharacteristic(
                    characteristic,
                    bytes,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                ) == BluetoothStatusCodes.SUCCESS

            } else {

                characteristic.writeType =
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT

                characteristic.value = bytes

                connection.writeCharacteristic(characteristic)
            }

            log(
                if (queued) {
                    "TX: $command (${bytes.size} byte UTF-8)"
                } else {
                    "BLE menolak perintah untuk dikirim."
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
    // LOG AND HELPERS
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
        return LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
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
