package fr.trottplay.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.TimeZone
import java.util.UUID

/**
 * La connexion Bluetooth avec la trottinette.
 *
 * Étapes : chercher la trottinette → se connecter → s'abonner à ses messages →
 * se présenter avec les identifiants du compte → demander l'état → recevoir
 * vitesse, batterie, etc. au fil de l'eau.
 *
 * LECTURE SEULE : on n'envoie que la présentation, la demande d'état et des accusés
 * de réception. Jamais de commande qui change un réglage de la trottinette.
 *
 * Désactivé par défaut (Réglages > Trottinette). Toutes les étapes sont écrites dans
 * un journal visible dans les Réglages, pour pouvoir comprendre ce qui coince.
 */
@SuppressLint("MissingPermission")
object ScooterLink {

    data class State(
        val status: String = "Désactivé",
        val connected: Boolean = false,
        val speedKmh: Float? = null,
        val batteryPct: Int? = null,
        /** Toutes les valeurs reçues, par numéro de DP, avec l'heure de la dernière mise à jour. */
        val dataPoints: Map<Int, TuyaBleProtocol.DataPoint> = emptyMap(),
        val found: List<Pair<String, String>> = emptyList(),   // (adresse, nom) des appareils vus
        /** Trottinettes « iSinwheel Club » (GT4...) : dernier message brut reçu, en hexadécimal. */
        val frameHex: String = "",
        val frameCount: Int = 0,
        /** Positions des octets qui ont déjà changé d'un message à l'autre (pour trouver la vitesse). */
        val changing: Set<String> = emptySet(),
        /** Valeur brute candidate pour la vitesse (trame 21, octets 5-6), en attendant l'étalonnage. */
        val speedRaw: Int? = null,
        val recording: Boolean = false,
        val recordedLines: Int = 0,
        val log: List<String> = emptyList(),
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    // Les deux « profils » Bluetooth possibles d'un appareil Tuya
    private val NOTIFY = listOf(uuid16(0x2B10), UUID.fromString("00000002-0000-1001-8001-00805f9b07d0"))
    private val WRITE = listOf(uuid16(0x2B11), UUID.fromString("00000001-0000-1001-8001-00805f9b07d0"))
    private val CCCD = uuid16(0x2902)
    private val TUYA_SERVICES = listOf(uuid16(0xA201), uuid16(0xFD50), uuid16(0x1910))
    private const val TUYA_MANUFACTURER = 0x07D0
    // Trottinettes de l'appli « iSinwheel Club » (GT4 Dual...) : infos envoyées en clair sur FF61
    private val PLAIN_NOTIFY = uuid16(0xFF61)
    private var plain = false
    private var plainBuffer = ByteArray(0)
    private val lastFrames = mutableMapOf<Int, ByteArray>()
    private var smoothSpeed: Float? = null

    // --- Enregistrement d'une balade (pour trouver la vraie vitesse) ---
    /** Vitesse GPS actuelle, fournie par l'écran principal, écrite à côté de chaque message. */
    @Volatile var gpsKmh: Float = 0f
    private var recorder: java.io.Writer? = null
    private var recordedLines = 0

    fun recordFile(ctx: Context) = java.io.File(ctx.cacheDir, "trott/enregistrement.csv")

    /** Démarre (ou arrête) l'enregistrement : chaque message reçu + la vitesse GPS du moment. */
    fun setRecording(ctx: Context, on: Boolean) {
        runCatching { recorder?.close() }
        recorder = null
        if (on) {
            val f = recordFile(ctx).apply { parentFile?.mkdirs() }
            recorder = f.bufferedWriter().also { it.write("heure_ms;vitesse_gps_kmh;message\n") }
            recordedLines = 0
        }
        _state.update { it.copy(recording = on, recordedLines = recordedLines) }
    }

    /**
     * TEMPORAIRE : envoie l'enregistrement au serveur TrottPlay (POST /depot, avec la clé).
     * Renvoie le nom du fichier rangé sur le serveur.
     */
    suspend fun uploadRecording(ctx: Context): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val server = BuildConfig.SERVER_URL.trimEnd('/')
        require(server.isNotBlank()) { "pas de serveur en ligne dans cette version" }
        val file = recordFile(ctx)
        val c = (java.net.URL("$server/depot").openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty("X-TrottPlay-Key", BuildConfig.API_KEY)
            setRequestProperty("Content-Type", "text/csv")
            setFixedLengthStreamingMode(file.length())
        }
        try {
            c.outputStream.use { out -> file.inputStream().use { it.copyTo(out) } }
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
            check(code in 200..299) { "code $code ${body.take(80)}" }
            body.trim()
        } finally { c.disconnect() }
    }

    private fun record(f: ByteArray) {
        val w = recorder ?: return
        if (recordedLines > 40_000) return   // environ 2 heures, largement assez
        runCatching {
            w.write("${System.currentTimeMillis()};${"%.1f".format(java.util.Locale.US, gpsKmh)};${TuyaBleProtocol.hex(f)}\n")
            w.flush()
        }
        recordedLines++
        if (recordedLines % 20 == 0) _state.update { it.copy(recordedLines = recordedLines) }
    }
    private val speedTimeout = Runnable { if (plain) { smoothSpeed = 0f; _state.update { it.copy(speedKmh = 0f, speedRaw = 0) } } }

    private val main = Handler(Looper.getMainLooper())
    private var context: Context? = null
    private var settings: ScooterSettings.Values? = null
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var keys: TuyaBleProtocol.Keys? = null
    private val reassembler = TuyaBleProtocol.Reassembler()
    private val queue = ArrayDeque<ByteArray>()
    private var writing = false
    private var seq = 1
    private var protocolVersion = 2
    private var running = false
    private var scanning = false
    private var retryDelay = 3_000L

    fun start(ctx: Context, values: ScooterSettings.Values) {
        stop()
        context = ctx.applicationContext
        settings = values
        running = true
        retryDelay = 3_000L
        connectOrScan()
    }

    fun stop() {
        running = false
        main.removeCallbacksAndMessages(null)
        stopScan()
        gatt?.let { runCatching { it.disconnect(); it.close() } }
        gatt = null; writeChar = null; keys = null
        queue.clear(); writing = false
        reassembler.reset()
        _state.update { it.copy(status = "Désactivé", connected = false, speedKmh = null, batteryPct = null) }
        ScooterBattery.percent = null
    }

    private fun adapter(): BluetoothAdapter? =
        (context?.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private fun connectOrScan() {
        if (!running) return
        val bt = adapter()
        if (bt == null || !bt.isEnabled) { setStatus("Bluetooth éteint"); retryLater(); return }
        val mac = settings?.address.orEmpty()
        if (mac.isNotBlank() && BluetoothAdapter.checkBluetoothAddress(mac)) connect(bt.getRemoteDevice(mac))
        else scan(bt)
    }

    // --- 1. Chercher la trottinette ---

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val rec = result.scanRecord ?: return
            val tuya = rec.serviceUuids?.any { it.uuid in TUYA_SERVICES } == true ||
                rec.serviceData?.keys?.any { it.uuid in TUYA_SERVICES } == true ||
                rec.getManufacturerSpecificData(TUYA_MANUFACTURER) != null
            // iSinwheel Club : le nom (GT4DUAL...) ou « wheel » dans les données d'annonce
            val raw = rec.bytes?.let { String(it, Charsets.ISO_8859_1) } ?: ""
            val isinwheel = raw.contains("wheel") || (rec.deviceName ?: "").startsWith("GT", ignoreCase = true)
            if (!tuya && !isinwheel) return
            val addr = result.device.address
            val name = rec.deviceName ?: result.device.name ?: "?"
            if (_state.value.found.none { it.first == addr }) {
                log("Trouvé : $name ($addr), signal ${result.rssi} dBm")
                _state.update { it.copy(found = it.found + (addr to name)) }
            }
            if (scanning) {
                // Premier appareil Tuya trouvé : on retient son adresse pour les fois suivantes
                stopScan()
                context?.let { ScooterSettings.saveAddress(it, addr) }
                settings = settings?.copy(address = addr)
                connect(result.device)
            }
        }
        override fun onScanFailed(errorCode: Int) { log("Recherche impossible (code $errorCode)"); scanning = false; retryLater() }
    }

    private fun scan(bt: BluetoothAdapter) {
        val scanner = bt.bluetoothLeScanner ?: run { retryLater(); return }
        setStatus("Recherche de la trottinette... (allume-la)")
        scanning = true
        val mode = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        runCatching { scanner.startScan(null, mode, scanCallback) }.onFailure { log("Recherche : ${it.message}"); scanning = false }
        main.postDelayed({ if (scanning) { stopScan(); setStatus("Trottinette introuvable"); retryLater() } }, 20_000)
    }

    private fun stopScan() {
        if (!scanning) return
        scanning = false
        runCatching { adapter()?.bluetoothLeScanner?.stopScan(scanCallback) }
    }

    // --- 2. Se connecter ---

    private fun connect(device: BluetoothDevice) {
        val ctx = context ?: return
        setStatus("Connexion à ${device.address}...")
        seq = 1; protocolVersion = 2; reassembler.reset(); queue.clear(); writing = false
        keys = settings?.takeIf { it.ready }?.let { TuyaBleProtocol.Keys(it.localKey) }
        plain = false; plainBuffer = ByteArray(0); lastFrames.clear()
        gatt = if (Build.VERSION.SDK_INT >= 23) device.connectGatt(ctx, false, callback, BluetoothDevice.TRANSPORT_LE)
            else device.connectGatt(ctx, false, callback)
    }

    private fun retryLater() {
        if (!running) return
        main.postDelayed({ connectOrScan() }, retryDelay)
        retryDelay = (retryDelay * 2).coerceAtMost(60_000L)
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) { main.post {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                log("Connecté, lecture des services...")
                g.discoverServices()
            } else {
                log("Déconnecté (code $status)")
                runCatching { g.close() }
                if (gatt == g) gatt = null
                _state.update { it.copy(connected = false, speedKmh = null) }
                setStatus("Déconnecté, nouvel essai bientôt")
                retryLater()
            }
        } }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { main.post {
            val chars = g.services.flatMap { it.characteristics }
            val notify = chars.firstOrNull { it.uuid in NOTIFY }
            val write = chars.firstOrNull { it.uuid in WRITE }
            log("Services : " + g.services.joinToString { shortUuid(it.uuid) })
            val plainNotify = chars.firstOrNull { it.uuid == PLAIN_NOTIFY }
            if (plainNotify != null) {
                // iSinwheel Club : pas de clé, on écoute simplement FF61.
                // On demande des messages plus longs que 20 octets (une trame en fait 27).
                plain = true
                if (!g.requestMtu(247)) subscribe(g, plainNotify)
                return@post
            }
            if (keys == null) {
                setStatus("Trottinette Tuya : il faut d'abord saisir localKey, uuid et deviceId")
                g.disconnect(); return@post
            }
            if (notify == null || write == null) {
                setStatus("Ce n'est pas un appareil Tuya (services inattendus)")
                g.disconnect(); return@post
            }
            writeChar = write
            g.setCharacteristicNotification(notify, true)
            val d = notify.getDescriptor(CCCD)
            if (d == null) { sendDeviceInfo(); return@post }
            writeDescriptor(g, d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        } }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) { main.post {
            log("Taille des messages : $mtu")
            g.services.flatMap { it.characteristics }.firstOrNull { it.uuid == PLAIN_NOTIFY }?.let { subscribe(g, it) }
        } }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { main.post {
            log("Abonné aux messages de la trottinette")
            if (plain) {
                retryDelay = 3_000L
                _state.update { it.copy(connected = true) }
                setStatus("Connectée")
            } else sendDeviceInfo()
        } }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { main.post {
            writing = false
            pump()
        } }

        @Deprecated("Android < 13")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION") val v = c.value ?: return
            val copy = v.copyOf()
            main.post { onChunk(copy) }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            val copy = value.copyOf()
            main.post { onChunk(copy) }
        }
    }

    // --- 3. Échanges ---

    private fun sendDeviceInfo() {
        setStatus("Présentation...")
        send(TuyaBleProtocol.DEVICE_INFO, ByteArray(0))
    }

    private fun send(code: Int, data: ByteArray, responseTo: Int = 0) {
        val k = keys ?: return
        val packets = runCatching { TuyaBleProtocol.buildPackets(k, seq++, code, data, responseTo, protocolVersion) }
            .getOrElse { log("Envoi impossible : ${it.message}"); return }
        queue.addAll(packets)
        pump()
    }

    /** Envoie les morceaux un par un (Android n'en accepte qu'un à la fois). */
    private fun pump() {
        if (writing) return
        val g = gatt ?: return
        val c = writeChar ?: return
        val next = queue.removeFirstOrNull() ?: return
        writing = true
        val ok = if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, next, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            @Suppress("DEPRECATION")
            c.value = next
            @Suppress("DEPRECATION")
            g.writeCharacteristic(c)
        }
        if (!ok) { writing = false; main.postDelayed({ queue.addFirst(next); pump() }, 50) }
    }

    private fun writeDescriptor(g: BluetoothGatt, d: BluetoothGattDescriptor, value: ByteArray) {
        if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, value)
        else {
            @Suppress("DEPRECATION")
            d.value = value
            @Suppress("DEPRECATION")
            g.writeDescriptor(d)
        }
    }

    /** Active les notifications d'une caractéristique (écoute seule). */
    private fun subscribe(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
        g.setCharacteristicNotification(c, true)
        c.getDescriptor(CCCD)?.let { writeDescriptor(g, it, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) }
    }

    /**
     * iSinwheel Club : chaque trame commence par 1A A1, l'octet 2 donne son type.
     *
     * Type 20 (état), à l'arrêt, batterie 99 % :
     *   1A A1 20 03 12 00 00 00 63 00 00 00 32 00 00 00 00 20 20 20 01 03 0D E8 0A 1F F1
     *   octet 8 = batterie (0x63 = 99 %), octet 12 = limite de vitesse (0x32 = 50 km/h).
     * Type 21 (en roulant), roue en l'air vers 15 puis 25 km/h :
     *   1A A1 21 03 12 39 00 58 16 0A 00 01 00 7F 01 00 00 00 00 13 0F 03 0D 21 3F 1F F1
     *   1A A1 21 03 12 1E 01 58 16 32 00 01 00 7F 01 00 00 00 00 13 0F 03 0D 1A 4A 1F F1
     *   octets 5-6 (nombre « petit-boutiste » : 57 puis 286) : sans doute la vitesse,
     *   unité encore à confirmer en comparant avec le compteur de la trottinette.
     */
    private fun onPlainChunk(chunk: ByteArray) {
        val startsFrame = chunk.size >= 2 && chunk[0] == 0x1A.toByte() && chunk[1] == 0xA1.toByte()
        if (startsFrame) {
            if (plainBuffer.isNotEmpty()) onPlainFrame(plainBuffer)
            plainBuffer = chunk
        } else {
            if (plainBuffer.isEmpty()) return
            plainBuffer += chunk
        }
        if (plainBuffer.size >= 27) { onPlainFrame(plainBuffer); plainBuffer = ByteArray(0) }
    }

    private fun onPlainFrame(f: ByteArray) {
        val s = settings ?: return
        if (f.size < 13) return
        val type = f[2].toInt() and 0xFF
        val prev = lastFrames[type]
        lastFrames[type] = f
        fun u8(i: Int) = f[i].toInt() and 0xFF
        val battery = if (type == 0x20) u8(8).takeIf { it in 0..100 } else null
        val raw = if (type == 0x21) u8(5) or (u8(6) shl 8) else null
        // ATTENTION : les octets 5-6 de la trame 21 ne sont finalement PAS la vitesse
        // (Ekhow : ça monte à fond d'accélérateur puis redescend, plutôt la puissance).
        // On n'affiche donc plus de vitesse trottinette, sauf réglage manuel (« N° vitesse » = 5),
        // et on garde la vitesse GPS en attendant l'analyse d'un enregistrement de balade.
        record(f)
        val scale = s.speedScale
        val speed = raw?.takeIf { s.speedDp == 5 }?.let {
            val now = (it * scale).toFloat()
            val prevSpeed = smoothSpeed
            val v = if (prevSpeed == null || now < 1f) now else prevSpeed + 0.3f * (now - prevSpeed)
            smoothSpeed = v
            v
        }
        if (raw != null) {
            // Plus de message « en roulant » pendant 2 s : la trott est à l'arrêt
            main.removeCallbacks(speedTimeout)
            main.postDelayed(speedTimeout, 2_000)
        }
        _state.update { st ->
            val changed = if (prev == null) emptyList() else
                f.indices.filter { it < prev.size && f[it] != prev[it] }.map { "%02X:%d".format(type, it) }
            val hex = "%02X".format(type) + " → " + f.joinToString(" ") { "%02X".format(it) }
            val others = st.frameHex.lines().filter { it.isNotBlank() && !it.startsWith("%02X ".format(type)) }
            st.copy(
                frameHex = (others + hex).sorted().joinToString("\n"),
                frameCount = st.frameCount + 1,
                changing = st.changing + changed,
                batteryPct = battery ?: st.batteryPct,
                speedRaw = raw ?: st.speedRaw,
                speedKmh = speed ?: st.speedKmh,
            )
        }
        _state.value.batteryPct?.let { ScooterBattery.percent = it }
    }

    private fun onChunk(chunk: ByteArray) {
        if (plain) { onPlainChunk(chunk); return }
        val k = keys ?: return
        val packet = runCatching { reassembler.add(chunk) }.getOrNull() ?: return
        val msg = runCatching { TuyaBleProtocol.decrypt(k, packet) }.getOrElse {
            log("Message illisible : ${it.message}"); return
        }
        when (msg.code) {
            TuyaBleProtocol.DEVICE_INFO -> {
                val info = runCatching { k.onDeviceInfo(msg.data) }.getOrElse { log("Infos : ${it.message}"); return }
                protocolVersion = info.protocolVersion
                log("Trottinette : protocole ${info.protocolVersionText}, logiciel ${info.deviceVersion}, matériel ${info.hardwareVersion}")
                val s = settings ?: return
                setStatus("Identification...")
                send(TuyaBleProtocol.PAIR, TuyaBleProtocol.pairingPayload(s.uuid, k, s.deviceId))
            }
            TuyaBleProtocol.PAIR -> {
                val result = msg.data.firstOrNull()?.toInt() ?: -1
                if (result == 0 || result == 2) {
                    log("Identification acceptée")
                    retryDelay = 3_000L
                    _state.update { it.copy(connected = true) }
                    setStatus("Connectée")
                    send(TuyaBleProtocol.DEVICE_STATUS, ByteArray(0))
                } else {
                    setStatus("Identification refusée (code $result) : vérifie uuid et deviceId")
                }
            }
            TuyaBleProtocol.DEVICE_STATUS -> log("Demande d'état acceptée")
            TuyaBleProtocol.TIME1_REQ, TuyaBleProtocol.TIME2_REQ -> {
                val now = System.currentTimeMillis()
                val tz = TimeZone.getDefault().getOffset(now) / 60_000
                send(msg.code, TuyaBleProtocol.timeResponse(msg.code, now, tz), msg.seq)
            }
            else -> {
                val (dps, ack) = runCatching { TuyaBleProtocol.parseDataPoints(msg) }.getOrElse {
                    log("Valeurs illisibles (code 0x%04x) : %s".format(msg.code, TuyaBleProtocol.hex(msg.data))); return
                }
                if (dps.isEmpty()) log("Message 0x%04x : %s".format(msg.code, TuyaBleProtocol.hex(msg.data)))
                // Accusé de réception, sinon la trottinette répète le message
                send(msg.code, ack, msg.seq)
                onDataPoints(dps)
            }
        }
    }

    private fun onDataPoints(dps: List<TuyaBleProtocol.DataPoint>) {
        if (dps.isEmpty()) return
        val s = settings ?: return
        _state.update { st ->
            val all = st.dataPoints + dps.associateBy { it.id }
            val speed = all[s.speedDp]?.number?.let { it * s.speedScale }?.toFloat()
            val battery = all[s.batteryDp]?.number?.toInt()?.takeIf { it in 0..100 }
            st.copy(dataPoints = all, speedKmh = speed ?: st.speedKmh, batteryPct = battery ?: st.batteryPct)
        }
        // Jauge « batterie de la trott » affichée à côté des onglets
        _state.value.batteryPct?.let { ScooterBattery.percent = it }
    }

    // --- Journal ---

    private fun setStatus(text: String) { _state.update { it.copy(status = text) }; log(text) }

    private fun log(line: String) {
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.FRANCE).format(java.util.Date())
        _state.update { it.copy(log = (it.log + "$time  $line").takeLast(80)) }
    }

    private fun uuid16(v: Int) = UUID.fromString("0000%04x-0000-1000-8000-00805f9b34fb".format(v))
    private fun shortUuid(u: UUID) = u.toString().let { if (it.endsWith("-0000-1000-8000-00805f9b34fb")) it.substring(4, 8) else it }
}
