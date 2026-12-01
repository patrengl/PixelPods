package de.pixelpods.core.bluetooth

import android.annotation.SuppressLint
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Prüft anhand des 16-Byte Identity Resolving Keys (IRK) gemäß Bluetooth Core Specification
 * (`ah(k, r)` mittels AES-128-ECB), ob eine rotierende Bluetooth-LE-Adresse (RPA) exakt zu den
 * eigenen gekoppelten AirPods Pro 2 gehört.
 *
 * Dadurch werden fremde AirPods oder andere Apple-Geräte in der Umgebung zu 100 % ignoriert.
 */
object RpaAddressResolver {

    fun matchesIrk(macAddress: String, irk: ByteArray): Boolean {
        if (irk.size != 16) return false
        val octets = parseMacOctets(macAddress) ?: return false
        if (matchesOrder(octets, irk)) return true

        val reversed = octets.reversedArray()
        return isRpaShaped(reversed) && matchesOrder(reversed, irk)
    }

    private fun parseMacOctets(mac: String): ByteArray? {
        val parts = mac.split(":")
        if (parts.size != 6) return null
        val bytes = ByteArray(6)
        for (i in 0 until 6) {
            val v = parts[i].toIntOrNull(16) ?: return null
            if (v !in 0..255) return null
            bytes[i] = v.toByte()
        }
        return bytes
    }

    private fun isRpaShaped(octets: ByteArray): Boolean =
        (octets[0].toInt() and 0xC0) == 0x40

    private fun matchesOrder(octets: ByteArray, irk: ByteArray): Boolean {
        val rpaLittleEndian = octets.reversedArray()
        val prand = rpaLittleEndian.copyOfRange(3, 6)
        val expectedHash = rpaLittleEndian.copyOfRange(0, 3)
        val computedHash = ah(irk, prand) ?: return false
        return expectedHash.contentEquals(computedHash)
    }

    /**
     * Bluetooth Core Spec Vol 3, Part H, 2.2.2: Random Address Hash Function `ah(k, r)`.
     */
    @SuppressLint("GetInstance")
    private fun ah(irk: ByteArray, prand3Bytes: ByteArray): ByteArray? {
        return runCatching {
            val rPadded = ByteArray(16)
            prand3Bytes.copyInto(rPadded, destinationOffset = 0, startIndex = 0, endIndex = 3)

            val cipher = Cipher.getInstance("AES/ECB/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(irk.reversedArray(), "AES"))
            val encrypted = cipher.doFinal(rPadded.reversedArray()).reversedArray()
            encrypted.copyOfRange(0, 3)
        }.getOrNull()
    }
}
