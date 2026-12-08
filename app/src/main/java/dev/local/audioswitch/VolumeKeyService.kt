package dev.local.audioswitch

import android.accessibilityservice.AccessibilityService
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Both volume keys pressed together toggles the media output, but only while a
 * Bluetooth headset is connected. The notification says where the sound went.
 */
class VolumeKeyService : AccessibilityService() {
    private val app get() = application as AudioSwitchApp
    private val chord = VolumeChordDetector()
    private val feedback by lazy { RouteFeedback(this) }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {}

    override fun onInterrupt() {}

    override fun onDestroy() {
        feedback.hide()
        super.onDestroy()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0) return false
        if (!chord.onKey(event.keyCode, event.eventTime)) return false
        if (!headsetConnected()) return false
        app.io.execute {
            var shown: RouteState? = null
            val state = app.controller.toggle { target ->
                shown = target
                feedback.show(target)
            }
            if (state != shown) feedback.show(state) // the route did not take
        }
        return false // the keys keep working; up+down cancel each other out
    }

    private fun headsetConnected(): Boolean = try {
        getSystemService(AudioManager::class.java)
            .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .any { it.type in HEADSET_TYPES }
    } catch (_: Throwable) {
        false
    }

    private companion object {
        val HEADSET_TYPES = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
        )
    }
}
