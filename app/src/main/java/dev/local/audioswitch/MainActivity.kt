package dev.local.audioswitch

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import rikka.shizuku.Shizuku

class MainActivity : Activity() {
    private val app get() = application as AudioSwitchApp
    private lateinit var status: TextView

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        app.bridge.bind()
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        status = findViewById(R.id.status)
        findViewById<Button>(R.id.toggle).setOnClickListener {
            app.io.execute {
                val state = app.controller.toggle()
                runOnUiThread { show(state) }
            }
        }
        findViewById<Button>(R.id.setup).setOnClickListener { setup() }
        findViewById<Button>(R.id.accessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        Shizuku.addRequestPermissionResultListener(permissionListener)
    }

    override fun onResume() {
        super.onResume()
        app.bridge.bind() // Shizuku may have started while this activity was away
        refresh()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        super.onDestroy()
    }

    private fun refresh() {
        app.io.execute {
            val state = app.bridge.current()
            runOnUiThread { show(state) }
        }
    }

    private fun show(state: RouteState) {
        status.text = state.label()
    }

    private fun setup() {
        // Shizuku can die between the check and the call; a tap must never crash.
        try {
            if (!Shizuku.pingBinder()) {
                packageManager.getLaunchIntentForPackage(RouteTileService.SHIZUKU_PACKAGE)
                    ?.let { startActivity(it) }
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refresh()
            } else {
                Shizuku.requestPermission(0)
            }
        } catch (_: Throwable) {
        }
    }
}

