package io.github.leoemaxie.revenant.core.hash

import kotlin.test.Test
import kotlin.test.assertEquals

class Sha256Test {
    @Test
    fun emptyInputMatchesFipsVector() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            Sha256.hex(ByteArray(0)),
        )
    }

    @Test
    fun shortInputMatchesFipsVector() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256.hex("abc".encodeToByteArray()),
        )
    }

    @Test
    fun twoBlockInputMatchesFipsVector() {
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            Sha256.hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".encodeToByteArray()),
        )
    }

    @Test
    fun oneMillionRepeatedBytesMatchFipsVector() {
        assertEquals(
            "cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0",
            Sha256.hex(ByteArray(1_000_000) { 'a'.code.toByte() }),
        )
    }

    @Test
    fun inputsAtPaddingBoundariesHashWithoutError() {
        // 55, 56 and 64 bytes sit on either side of the point where padding needs a second block.
        listOf(55, 56, 63, 64, 65).forEach { size ->
            assertEquals(64, Sha256.hex(ByteArray(size) { it.toByte() }).length)
        }
    }
}
