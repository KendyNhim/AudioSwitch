package dev.local.audioswitch

import android.app.Application
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Holds the single bridge/controller pair shared by the tile and the activity. */
class AudioSwitchApp : Application() {
    val bridge: ShizukuRouteBridge by lazy { ShizukuRouteBridge(this) }
    val controller: RouteController by lazy { RouteController(bridge) }

    /** Single queue keeps rapid tap order; controller.toggle() is also synchronized. */
    val io: ExecutorService by lazy { Executors.newSingleThreadExecutor() }

    override fun onCreate() {
        super.onCreate()
        bridge.bind()
    }
}
