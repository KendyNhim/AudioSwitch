package dev.local.audioswitch

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.TileService
import rikka.shizuku.Shizuku

class RouteTileService : TileService() {
    private val app get() = application as AudioSwitchApp
    private val main = Handler(Looper.getMainLooper())

    override fun onStartListening() {
        app.bridge.bind()
        app.io.execute {
            val state = app.bridge.current()
            main.post {
                qsTile?.apply {
                    label = state.label()
                    updateTile()
                }
            }
        }
    }

    override fun onClick() {
        val app = app
        app.io.execute {
            // Nothing can be toggled without a live Shizuku; send the user there instead.
            if (!Shizuku.pingBinder() && app.bridge.current() == RouteState.UNKNOWN) {
                main.post { openShizuku() }
                return@execute
            }
            val state = app.controller.toggle()
            main.post {
                qsTile?.apply {
                    label = state.label()
                    updateTile()
                }
            }
        }
    }

    private fun openShizuku() {
        val intent = packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE) ?: return
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    }
}
