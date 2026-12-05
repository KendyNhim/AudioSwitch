package dev.local.audioswitch

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import rikka.shizuku.Shizuku

class ShizukuRouteBridge(context: Context) : RouteBridge {
    @Volatile
    private var service: IRouteService? = null

    private val args = Shizuku.UserServiceArgs(ComponentName(context, RouteService::class.java))
        .daemon(false)
        .processNameSuffix("route")
        .debuggable(false)
        .version(1)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = IRouteService.Stub.asInterface(binder)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
        }
    }

    init {
        // Shizuku not running (or not granted yet): stay unbound and degrade to UNKNOWN.
        try {
            Shizuku.bindUserService(args, connection)
        } catch (_: Throwable) {
        }
    }

    override fun current(): RouteState = try {
        when (service?.state) {
            0 -> RouteState.DEFAULT
            1 -> RouteState.SPEAKER
            else -> RouteState.UNKNOWN
        }
    } catch (_: Throwable) {
        RouteState.UNKNOWN
    }

    override fun apply(target: RouteState): Boolean = try {
        when (target) {
            RouteState.SPEAKER -> service?.setSpeaker() ?: false
            RouteState.DEFAULT -> service?.setDefault() ?: false
            RouteState.UNKNOWN -> false
        }
    } catch (_: Throwable) {
        false
    }
}
