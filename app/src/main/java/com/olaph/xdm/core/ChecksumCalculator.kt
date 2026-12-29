package com.olaph.xdm.core

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.InputStream
import java.security.MessageDigest

enum class HashAlgorithm(val label: String, val jcaName: String, val hexLength: Int) {
    SHA_256("SHA-256", "SHA-256", 64),
    MD5("MD5", "MD5", 32),
    SHA_1("SHA-1", "SHA-1", 40),
}

/**
 * Streaming file checksum calculator & verifier for completed downloads (ISOs, APKs, archives).
 * Pure JVM, cancellable, and zero-allocation inside the read loop.
 */
object ChecksumCalculator {
    private const val BUFFER_SIZE = 128 * 1024
    private const val PROGRESS_STEP = 1024L * 1024L
    private val HEX = "0123456789abcdef".toCharArray()
    private val PREFIX = Regex("^(?:sha-?256|sha-?1|md5)\\s*[:=]\\s*", RegexOption.IGNORE_CASE)

    suspend fun compute(
        input: InputStream,
        algorithm: HashAlgorithm,
        totalBytes: Long = -1L,
        onProgress: (readBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): String {
        val md = MessageDigest.getInstance(algorithm.jcaName)
        val buf = ByteArray(BUFFER_SIZE)
        var readTotal = 0L
        var lastReported = 0L
        input.use { stream ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = stream.read(buf)
                if (n < 0) break
                if (n > 0) {
                    md.update(buf, 0, n)
                    readTotal += n
                    if (readTotal - lastReported >= PROGRESS_STEP) {
                        lastReported = readTotal
                        onProgress(readTotal, totalBytes)
                    }
                }
            }
        }
        onProgress(readTotal, totalBytes)
        return toHex(md.digest())
    }

    /** Strips optional algorithm prefixes (`sha256:`), whitespace, hyphens and colons; lowercases. */
    fun normalize(raw: String): String {
        val stripped = raw.trim().replace(PREFIX, "")
        val sb = StringBuilder(stripped.length)
        for (c in stripped) {
            if (c.isWhitespace() || c == ':' || c == '-') continue
            sb.append(c.lowercaseChar())
        }
        return sb.toString()
    }

    fun isValidHex(normalized: String, algorithm: HashAlgorithm): Boolean =
        normalized.length == algorithm.hexLength && normalized.all { it in '0'..'9' || it in 'a'..'f' }

    /** Exact normalized match check (returns false if expected input is blank). */
    fun matches(actualHex: String, expectedRaw: String): Boolean {
        val expected = normalize(expectedRaw)
        if (expected.isEmpty()) return false
        val actual = normalize(actualHex)
        if (actual.length != expected.length) return false
        var diff = 0
        for (i in actual.indices) diff = diff or (actual[i].code xor expected[i].code)
        return diff == 0
    }

    private fun toHex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = HEX[v ushr 4]
            out[i * 2 + 1] = HEX[v and 0x0F]
        }
        return String(out)
    }
}
