package dev.local.audioswitch

import android.view.KeyEvent

/**
 * Both volume keys pressed together. The keys still reach the system (up+down cancel
 * out), so this only reports the chord; it never consumes a key.
 */
class VolumeChordDetector(
    private val windowMs: Long = 300,
    private val debounceMs: Long = 600,
) {
    private var lastCode = 0
    private var lastAt = 0L
    private var firedAt = -debounceMs

    fun onKey(code: Int, nowMs: Long): Boolean {
        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        if (nowMs - firedAt < debounceMs) return false
        val chord = lastCode != 0 && lastCode != code && nowMs - lastAt <= windowMs
        if (chord) {
            firedAt = nowMs
            lastCode = 0
        } else {
            lastCode = code
            lastAt = nowMs
        }
        return chord
    }
}
