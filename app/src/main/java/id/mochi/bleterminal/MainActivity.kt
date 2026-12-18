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
        log("Mochi BLE Terminal V3 siap.")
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
