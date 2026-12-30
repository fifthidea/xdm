package com.olaph.xdm.core

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class ChecksumCalculatorTest {
    @Test fun matchesStandardVectorsForAllAlgorithms() = runTest {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            ChecksumCalculator.compute(ByteArrayInputStream("abc".toByteArray()), HashAlgorithm.SHA_256),
        )
        assertEquals(
            "900150983cd24fb0d6963f7d28e17f72",
            ChecksumCalculator.compute(ByteArrayInputStream("abc".toByteArray()), HashAlgorithm.MD5),
        )
        assertEquals(
            "a9993e364706816aba3e25717850c26c9cd0d89d",
            ChecksumCalculator.compute(ByteArrayInputStream("abc".toByteArray()), HashAlgorithm.SHA_1),
        )
    }

    @Test fun streamsMultiMegabyteDataAndReportsProgress() = runTest {
        val payload = ByteArray(2 * 1024 * 1024 + 17) { (it * 31).toByte() }
        val marks = ArrayList<Long>()
        val hash = ChecksumCalculator.compute(ByteArrayInputStream(payload), HashAlgorithm.SHA_256, payload.size.toLong()) { read, _ ->
            marks += read
        }
        assertEquals(64, hash.length)
        assertTrue("expected intermediate progress", marks.size >= 2)
        assertEquals(payload.size.toLong(), marks.last())
    }

    @Test fun normalizesAndComparesExpectedHashes() {
        val actual = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertTrue(ChecksumCalculator.matches(actual, "SHA-256: BA7816BF 8F01CFEA 414140DE 5DAE2223 B00361A3 96177A9C B410FF61 F20015AD"))
        assertTrue(ChecksumCalculator.matches(actual, "sha256=$actual"))
        assertFalse(ChecksumCalculator.matches(actual, ""))
        assertFalse(ChecksumCalculator.matches(actual, "0".repeat(64)))
        assertTrue(ChecksumCalculator.isValidHex(actual, HashAlgorithm.SHA_256))
        assertFalse(ChecksumCalculator.isValidHex("not-hex", HashAlgorithm.SHA_256))
    }
}
