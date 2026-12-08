package dev.local.audioswitch

import android.view.KeyEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeChordDetectorTest {
    private val up = KeyEvent.KEYCODE_VOLUME_UP
    private val down = KeyEvent.KEYCODE_VOLUME_DOWN

    @Test fun `same key twice is not a chord`() {
        val d = VolumeChordDetector()
        assertFalse(d.onKey(up, 0))
        assertFalse(d.onKey(up, 100))
    }

    @Test fun `both keys inside the window fire once`() {
        val d = VolumeChordDetector()
        assertFalse(d.onKey(up, 0))
        assertTrue(d.onKey(down, 100))
    }

    @Test fun `both keys too far apart do not fire`() {
        val d = VolumeChordDetector()
        assertFalse(d.onKey(up, 0))
        assertFalse(d.onKey(down, 400))
    }

    @Test fun `third press during the debounce does not fire again`() {
        val d = VolumeChordDetector()
        d.onKey(up, 0)
        assertTrue(d.onKey(down, 100))
        assertFalse(d.onKey(up, 300))
    }

    @Test fun `chord fires again after the debounce`() {
        val d = VolumeChordDetector()
        d.onKey(up, 0)
        assertTrue(d.onKey(down, 100))
        d.onKey(up, 1000)
        assertTrue(d.onKey(down, 1100))
    }

    @Test fun `other keys are ignored`() {
        val d = VolumeChordDetector()
        assertFalse(d.onKey(KeyEvent.KEYCODE_POWER, 0))
        assertFalse(d.onKey(KeyEvent.KEYCODE_VOLUME_DOWN, 100))
    }
}
