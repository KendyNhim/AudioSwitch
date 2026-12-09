package dev.local.audioswitch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 24-byte input_event record; only type (16), code (18) and value (20) are read. */
class InputKeysTest {
    private fun record(type: Int, code: Int, value: Int = 1): ByteArray = ByteArray(24).apply {
        this[16] = type.toByte()
        this[18] = code.toByte()
        this[20] = value.toByte()
    }

    @Test
    fun linuxVolumeCodesBecomeAndroidKeyCodes() {
        assertEquals(24, InputKeys.keyCode(record(1, 115))) // KEY_VOLUMEUP -> KEYCODE_VOLUME_UP
        assertEquals(25, InputKeys.keyCode(record(1, 114))) // KEY_VOLUMEDOWN -> KEYCODE_VOLUME_DOWN
    }

    @Test
    fun otherKeysAreIgnored() {
        assertNull(InputKeys.keyCode(record(1, 116))) // KEY_POWER
    }

    @Test
    fun nonKeyEventsAreIgnored() {
        assertNull(InputKeys.keyCode(record(2, 115))) // EV_REL with a volume code
    }
}
