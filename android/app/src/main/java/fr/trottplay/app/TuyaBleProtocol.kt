package fr.trottplay.app

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Le « langage » Bluetooth des trottinettes iSinwheel.
 *
 * L'appli officielle iSinwheel est une version renommée de Smart Life (marque Tuya),
 * donc la trottinette parle le protocole Bluetooth standard de Tuya :
 * - chaque message est chiffré (AES) avec une clé propre à la trottinette, la « localKey »,
 *   qu'on récupère depuis le compte Tuya (voir docs/trottinette-bluetooth.md) ;
 * - les infos (vitesse, batterie...) arrivent sous forme de « points de données » (DP) :
 *   un numéro, un type et une valeur.
 *
 * Ce fichier ne fait que fabriquer et décoder des messages, sans Bluetooth :
 * la connexion elle-même est dans ScooterLink.kt.
 *
 * LECTURE SEULE : TrottPlay ne fabrique jamais de commande qui change un réglage
 * de la trottinette (pas de message 0x0002 « écrire des DP »). Seuls existent ici
 * la présentation (identifiants), la demande d'état et les accusés de réception.
 *
 * Basé sur l'implémentation open source ha_tuya_ble (intégration Home Assistant).
 */
object TuyaBleProtocol {
    // Types de messages
    const val DEVICE_INFO = 0x0000      // « qui es-tu ? » → renvoie le nombre aléatoire de session
    const val PAIR = 0x0001             // présentation avec les identifiants du compte
    const val DEVICE_STATUS = 0x0003    // « envoie-moi toutes tes valeurs »
    const val RECEIVE_DP = 0x8001       // la trottinette envoie des valeurs
    const val RECEIVE_TIME_DP = 0x8003
    const val RECEIVE_SIGN_DP = 0x8004
    const val RECEIVE_SIGN_TIME_DP = 0x8005
    const val RECEIVE_DP_V4 = 0x8006
    const val RECEIVE_TIME_DP_V4 = 0x8007
    const val TIME1_REQ = 0x8011        // la trottinette demande l'heure
    const val TIME2_REQ = 0x8012

    private const val GATT_MTU = 20
    private val random = SecureRandom()

    /** Une valeur reçue de la trottinette : numéro de DP, type, valeur brute et décodée. */
    data class DataPoint(val id: Int, val type: Int, val raw: ByteArray, val value: Any) {
        val typeName get() = when (type) {
            0 -> "raw"; 1 -> "bool"; 2 -> "nombre"; 3 -> "texte"; 4 -> "choix"; 5 -> "bits"; else -> "?"
        }
        /** Valeur numérique si elle en a une (nombre, choix, booléen). */
        val number: Long? get() = when (value) {
            is Long -> value
            is Boolean -> if (value) 1 else 0
            else -> null
        }
    }

    /** Un message déchiffré. */
    class Message(val seq: Int, val responseTo: Int, val code: Int, val data: ByteArray)

    /** Les clés de chiffrement, calculées à partir de la localKey du compte. */
    class Keys(localKey: String) {
        /** Seuls les 6 premiers caractères de la localKey servent. */
        val localKey6: ByteArray = localKey.take(6).toByteArray(Charsets.UTF_8)
        val loginKey: ByteArray = md5(localKey6)
        var sessionKey: ByteArray? = null
        var authKey: ByteArray? = null

        fun keyFor(securityFlag: Int): ByteArray? = when (securityFlag) {
            1 -> authKey
            4 -> loginKey
            5 -> sessionKey
            else -> null
        }

        /** Après la réponse à DEVICE_INFO : clé de session = MD5(localKey[0..6] + srand). */
        fun onDeviceInfo(data: ByteArray): DeviceInfo {
            require(data.size >= 46) { "Réponse DEVICE_INFO trop courte (${data.size} octets)" }
            val srand = data.copyOfRange(6, 12)
            sessionKey = md5(localKey6 + srand)
            authKey = data.copyOfRange(14, 46)
            return DeviceInfo(
                deviceVersion = "${u(data[0])}.${u(data[1])}",
                protocolVersion = u(data[2]),
                protocolVersionText = "${u(data[2])}.${u(data[3])}",
                bound = data[5].toInt() != 0,
                hardwareVersion = "${u(data[12])}.${u(data[13])}",
            )
        }
    }

    data class DeviceInfo(
        val deviceVersion: String,
        val protocolVersion: Int,
        val protocolVersionText: String,
        val bound: Boolean,
        val hardwareVersion: String,
    )

    /** Contenu du message PAIR : uuid + localKey[0..6] + deviceId, complété à 44 octets. */
    fun pairingPayload(uuid: String, keys: Keys, deviceId: String): ByteArray {
        val out = uuid.toByteArray() + keys.localKey6 + deviceId.toByteArray()
        return if (out.size >= 44) out else out + ByteArray(44 - out.size)
    }

    /**
     * Fabrique un message prêt à envoyer, découpé en morceaux de 20 octets.
     * DEVICE_INFO est chiffré avec la clé de connexion (drapeau 4), le reste avec la clé de session (5).
     */
    fun buildPackets(
        keys: Keys, seq: Int, code: Int, data: ByteArray, responseTo: Int = 0,
        protocolVersion: Int = 2, iv: ByteArray = ByteArray(16).also { random.nextBytes(it) },
    ): List<ByteArray> {
        val (key, flag) = if (code == DEVICE_INFO) keys.loginKey to 4 else (keys.sessionKey ?: error("Pas encore de clé de session")) to 5
        val raw = ByteArrayOutputStream()
        raw.write(int32(seq)); raw.write(int32(responseTo)); raw.write(int16(code)); raw.write(int16(data.size))
        raw.write(data)
        val crc = crc16(raw.toByteArray())
        raw.write(int16(crc))
        while (raw.size() % 16 != 0) raw.write(0)
        val encrypted = byteArrayOf(flag.toByte()) + iv + aes(Cipher.ENCRYPT_MODE, key, iv, raw.toByteArray())

        val packets = mutableListOf<ByteArray>()
        var pos = 0
        var num = 0
        while (pos < encrypted.size) {
            val head = ByteArrayOutputStream()
            head.write(varint(num))
            if (num == 0) {
                head.write(varint(encrypted.size))
                head.write(protocolVersion shl 4)
            }
            val take = minOf(GATT_MTU - head.size(), encrypted.size - pos)
            head.write(encrypted, pos, take)
            packets += head.toByteArray()
            pos += take; num++
        }
        return packets
    }

    /**
     * Recolle les morceaux reçus de la trottinette (notifications Bluetooth de 20 octets)
     * et rend le message entier une fois complet.
     */
    class Reassembler {
        private var buffer = ByteArrayOutputStream()
        private var expectedNum = 0
        private var expectedLength = 0

        /** Renvoie le message chiffré complet, ou null s'il manque encore des morceaux. */
        fun add(chunk: ByteArray): ByteArray? {
            var (num, pos) = readVarint(chunk, 0)
            if (num != expectedNum) {
                reset()
                if (num != 0) return null   // morceau orphelin : on attend le début du message suivant
            }
            if (num == 0) {
                buffer = ByteArrayOutputStream()
                val (len, p) = readVarint(chunk, pos)
                expectedLength = len
                pos = p + 1   // octet de version du protocole
            }
            buffer.write(chunk, pos, chunk.size - pos)
            expectedNum++
            return when {
                buffer.size() > expectedLength -> { reset(); null }
                buffer.size() == expectedLength -> buffer.toByteArray().also { reset() }
                else -> null
            }
        }

        fun reset() { buffer = ByteArrayOutputStream(); expectedNum = 0; expectedLength = 0 }
    }

    /** Déchiffre un message complet et vérifie son CRC. */
    fun decrypt(keys: Keys, packet: ByteArray): Message {
        val flag = u(packet[0])
        val key = keys.keyFor(flag) ?: error("Clé inconnue pour le drapeau $flag")
        val iv = packet.copyOfRange(1, 17)
        val raw = aes(Cipher.DECRYPT_MODE, key, iv, packet.copyOfRange(17, packet.size))
        val seq = readInt32(raw, 0)
        val responseTo = readInt32(raw, 4)
        val code = readInt16(raw, 8)
        val length = readInt16(raw, 10)
        val end = 12 + length
        require(raw.size >= end) { "Message tronqué" }
        if (raw.size >= end + 2) {
            require(crc16(raw.copyOfRange(0, end)) == readInt16(raw, end)) { "CRC invalide (mauvaise localKey ?)" }
        }
        return Message(seq, responseTo, code, raw.copyOfRange(12, end))
    }

    /** Lit les valeurs (DP) d'un message reçu. Renvoie la liste et l'accusé de réception à renvoyer. */
    fun parseDataPoints(msg: Message): Pair<List<DataPoint>, ByteArray> {
        val d = msg.data
        return when (msg.code) {
            RECEIVE_DP -> parseV3(d, 0) to ByteArray(0)
            RECEIVE_SIGN_DP -> (parseDps(d, 3, 1) ?: parseV3(d, 2)) to signAck(d)
            RECEIVE_TIME_DP -> parseV3(d, skipTimestamp(d, 0)) to ByteArray(0)
            RECEIVE_SIGN_TIME_DP -> parseV3(d, skipTimestamp(d, 3)) to signAck(d)
            // Format v4 : pas documenté dans ha_tuya_ble, on essaie les dispositions plausibles.
            RECEIVE_DP_V4, RECEIVE_TIME_DP_V4 -> guessV4(d) to ByteArray(0)
            else -> emptyList<DataPoint>() to ByteArray(0)
        }
    }

    /** Réponse à une demande d'heure de la trottinette. */
    fun timeResponse(code: Int, nowMillis: Long, tzOffsetMinutes: Int): ByteArray {
        val tz = tzOffsetMinutes * 100 / 60   // format Tuya : heures × 100
        return if (code == TIME1_REQ) {
            nowMillis.toString().toByteArray() + int16(tz)
        } else {
            val c = java.util.Calendar.getInstance().apply { timeInMillis = nowMillis }
            byteArrayOf(
                (c.get(java.util.Calendar.YEAR) % 100).toByte(),
                (c.get(java.util.Calendar.MONTH) + 1).toByte(),
                c.get(java.util.Calendar.DAY_OF_MONTH).toByte(),
                c.get(java.util.Calendar.HOUR_OF_DAY).toByte(),
                c.get(java.util.Calendar.MINUTE).toByte(),
                c.get(java.util.Calendar.SECOND).toByte(),
                ((c.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7).toByte(),   // lundi = 0
            ) + int16(tz)
        }
    }

    private fun signAck(d: ByteArray) = byteArrayOf(d[0], d[1], d[2], 0)

    private fun skipTimestamp(d: ByteArray, start: Int): Int = when (u(d[start])) {
        0 -> start + 1 + 13
        1 -> start + 1 + 4
        else -> error("Horodatage inconnu")
    }

    private fun parseV3(d: ByteArray, start: Int): List<DataPoint> = parseDps(d, start, 1) ?: emptyList()

    private fun guessV4(d: ByteArray): List<DataPoint> {
        for (start in listOf(0, 1, 2, 3, 4, 5, 6, 7, 9, 10)) for (lenBytes in listOf(2, 1)) {
            val r = parseDps(d, start, lenBytes)
            if (!r.isNullOrEmpty()) return r
        }
        return emptyList()
    }

    /** Suite de [id][type][longueur sur 1 ou 2 octets][valeur]. null si ça ne tombe pas juste. */
    private fun parseDps(d: ByteArray, start: Int, lenBytes: Int): List<DataPoint>? {
        val out = mutableListOf<DataPoint>()
        var pos = start
        while (pos < d.size) {
            if (d.size - pos < 2 + lenBytes) return null
            val id = u(d[pos]); val type = u(d[pos + 1])
            if (type > 5) return null
            val len = if (lenBytes == 1) u(d[pos + 2]) else readInt16(d, pos + 2)
            pos += 2 + lenBytes
            if (pos + len > d.size) return null
            val raw = d.copyOfRange(pos, pos + len)
            val value: Any = when (type) {
                1 -> raw.any { it.toInt() != 0 }
                2, 4 -> signed(raw)
                3 -> String(raw, Charsets.UTF_8)
                else -> raw.joinToString("") { "%02x".format(it) }
            }
            out += DataPoint(id, type, raw, value)
            pos += len
        }
        return out
    }

    // --- Petits outils ---

    fun crc16(data: ByteArray): Int {
        var crc = 0xFFFF
        for (b in data) {
            crc = crc xor u(b)
            repeat(8) { crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1 }
        }
        return crc
    }

    fun varint(value: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var v = value
        do {
            var b = v and 0x7F
            v = v ushr 7
            if (v != 0) b = b or 0x80
            out.write(b)
        } while (v != 0)
        return out.toByteArray()
    }

    private fun readVarint(d: ByteArray, start: Int): Pair<Int, Int> {
        var result = 0
        var i = 0
        while (i < 5) {
            val b = u(d[start + i])
            result = result or ((b and 0x7F) shl (7 * i))
            i++
            if (b and 0x80 == 0) break
        }
        return result to start + i
    }

    fun md5(b: ByteArray): ByteArray = MessageDigest.getInstance("MD5").digest(b)

    private fun aes(mode: Int, key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray =
        Cipher.getInstance("AES/CBC/NoPadding").run {
            init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(iv)); doFinal(data)
        }

    private fun u(b: Byte) = b.toInt() and 0xFF
    private fun int32(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
    private fun int16(v: Int) = byteArrayOf((v ushr 8).toByte(), v.toByte())
    private fun readInt32(d: ByteArray, p: Int) = (u(d[p]) shl 24) or (u(d[p + 1]) shl 16) or (u(d[p + 2]) shl 8) or u(d[p + 3])
    private fun readInt16(d: ByteArray, p: Int) = (u(d[p]) shl 8) or u(d[p + 1])
    private fun signed(raw: ByteArray): Long {
        if (raw.isEmpty()) return 0
        var v = raw[0].toLong()   // premier octet signé
        for (i in 1 until raw.size) v = (v shl 8) or (raw[i].toLong() and 0xFF)
        return v
    }

    fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}
