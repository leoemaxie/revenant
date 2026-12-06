package io.github.leoemaxie.revenant.ui.platform

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class Base64TextTest {
    @Test
    fun matchesTheStandardVectors() {
        // RFC 4648 section 10.
        val vectors =
            mapOf(
                "" to "",
                "f" to "Zg==",
                "fo" to "Zm8=",
                "foo" to "Zm9v",
                "foob" to "Zm9vYg==",
                "fooba" to "Zm9vYmE=",
                "foobar" to "Zm9vYmFy",
            )
        vectors.forEach { (plain, encoded) ->
            assertEquals(encoded, Base64Text.encode(plain.encodeToByteArray()))
            assertEquals(plain, Base64Text.decode(encoded)?.decodeToString())
        }
    }

    @Test
    fun roundTripsEveryByte() {
        val bytes = ByteArray(256) { it.toByte() }
        assertContentEquals(bytes, Base64Text.decode(Base64Text.encode(bytes)))
    }

    @Test
    fun rejectsBadInput() {
        assertNull(Base64Text.decode("abc"))
        assertNull(Base64Text.decode("ab!d"))
        assertNull(Base64Text.decode("a=bc"))
        assertNull(Base64Text.decode("Zg==Zg=="))
    }
}
