package dev.local.audioswitch

import android.os.SystemClock
import android.view.KeyEvent
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Volume keys read straight from /dev/input as the shell UID, so the app needs no
 * accessibility service. On V2366GA VOLUME_UP arrives on gpio-keys and
 * VOLUME_DOWN on pmic_resin, so every readable device feeds one callback.
 *
 * The read is a copy of the event: the system still gets every key, so volume
 * moves one step per press exactly as it did with the old accessibility filter.
 */
class InputKeys(private val onKey: (code: Int, atMs: Long) -> Unit) {
    private val started = AtomicBoolean()

    fun start() {
        if (!started.compareAndSet(false, true)) return
        File("/dev/input").listFiles()
            ?.filter { it.name.startsWith("event") }
            ?.forEach { device ->
                Thread({ read(device) }, "keys-${device.name}").apply { isDaemon = true }.start()
            }
    }

    private fun read(file: File) {
        try {
            DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
                val record = ByteArray(RECORD)
                while (!Thread.currentThread().isInterrupted) {
                    input.readFully(record)
                    val code = keyCode(record) ?: continue
                    if (le32(record, 20) != 0) onKey(code, SystemClock.elapsedRealtime()) // 0 = release
                }
            }
        } catch (_: Throwable) {
            // Not every node is ours to read, and the process can die under us.
        }
    }

    companion object {
        private const val RECORD = 24 // input_event on 64-bit: timeval 16 + type 2 + code 2 + value 4
        private const val EV_KEY = 1
        private const val KEY_VOLUMEUP = 115
        private const val KEY_VOLUMEDOWN = 114

        /**
         * Android key code of a volume press in one raw record, or null for any other
         * event. /dev/input reports Linux codes 114/115; the chord detector works in
         * Android codes, so the translation happens once, here.
         */
        internal fun keyCode(record: ByteArray): Int? {
            if (le16(record, 16) != EV_KEY) return null
            return when (le16(record, 18)) {
                KEY_VOLUMEUP -> KeyEvent.KEYCODE_VOLUME_UP
                KEY_VOLUMEDOWN -> KeyEvent.KEYCODE_VOLUME_DOWN
                else -> null
            }
        }

        private fun le16(b: ByteArray, at: Int): Int =
            (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)

        private fun le32(b: ByteArray, at: Int): Int = le16(b, at) or (le16(b, at + 2) shl 16)
    }
}
