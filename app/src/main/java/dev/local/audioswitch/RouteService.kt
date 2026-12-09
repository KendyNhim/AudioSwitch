package dev.local.audioswitch

import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Runs as the shell UID under Shizuku. Owns the chord now that there is no
 * accessibility service: the keys come from /dev/input and the route write
 * happens here, with no app process involved.
 */
class RouteService : IRouteService.Stub() {
    // One detector, because the two volume keys sit on different input devices.
    private val chord = VolumeChordDetector()

    // A strategy write costs ~170 ms; keep it off the key-reading threads.
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "route-toggle").apply { isDaemon = true }
    }

    // Held for the life of the process; releasing it lets the next service read keys.
    private val lock: FileChannel?

    init {
        lock = chordLock()
        // A leftover service from an earlier bind reads the same keys, so the chord
        // would fire twice and cancel itself out. Only the lock holder watches keys.
        if (lock != null) InputKeys { code, atMs -> onKey(code, atMs) }.start()
    }

    override fun setSpeaker(): Boolean = AudioStrategy.setSpeaker()

    override fun setDefault(): Boolean = AudioStrategy.setDefault()

    override fun getState(): Int = AudioStrategy.current().code()

    // Shizuku calls this reflectively when it tears the user service down.
    fun destroy() {
        worker.shutdownNow()
    }

    private fun onKey(code: Int, atMs: Long) {
        if (synchronized(chord) { chord.onKey(code, atMs) }) worker.execute { toggle() }
    }

    private fun toggle() {
        val target = AudioStrategy.current().toggleTarget()
        // Only pin to the speaker while media is still on the headset; unpinning
        // is always allowed, or one press would leave the phone stuck on speaker.
        if (target == RouteState.SPEAKER && !AudioStrategy.mediaOnBluetooth()) return
        if (target == RouteState.SPEAKER) AudioStrategy.setSpeaker() else AudioStrategy.setDefault()
    }

    companion object {
        private const val LOCK_PATH = "/data/local/tmp/audioswitch-chord.lock"

        /**
         * Claims the right to read the volume keys, or null when another shell service
         * already holds it. An advisory fcntl lock, so the kernel drops it if this process
         * dies. If the path cannot be used on some other ROM, stay permissive: a duplicate
         * toggle is better than a dead chord.
         */
        private fun chordLock(): FileChannel? {
            val path = File(LOCK_PATH).toPath()
            return try {
                val channel = FileChannel.open(
                    path,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE,
                )
                if (channel.tryLock() != null) {
                    channel
                } else {
                    channel.close()
                    null
                }
            } catch (_: Throwable) {
                runCatching {
                    FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
                }.getOrNull()
            }
        }
    }
}
