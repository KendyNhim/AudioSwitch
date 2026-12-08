package dev.local.audioswitch

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import java.util.concurrent.Executors
import rikka.shizuku.Shizuku

class ShizukuRouteBridge(context: Context) : RouteBridge {
    @Volatile
    private var service: IRouteService? = null

    @Volatile
    private var bound = false

    /** bindUserService blocks while the user service starts; never on the main thread. */
    private val binder = Executors.newSingleThreadExecutor()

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
            bound = false
        }

        override fun onBindingDied(name: ComponentName?) {
            service = null
            bound = false
        }
    }

    init {
        bind()
        // Registered after bind() so sticky callback sees binder ready.
        Shizuku.addBinderReceivedListenerSticky { bind() }
        Shizuku.addBinderDeadListener {
            service = null
            bound = false
        }
    }

    /** Idempotent: safe to call on every tap, permission grant, and binder arrival. */
    @Synchronized
    fun bind() {
        binder.execute {
            if (bound || !Shizuku.pingBinder()) return@execute
            try {
                Shizuku.bindUserService(args, connection)
                bound = true
            } catch (_: Throwable) {
            }
        }
    }

    override fun current(): RouteState {
        // Cold start: the user service binds ~1s after this is first read, and unbound
        // must not be mistaken for "Shizuku missing". Never called on the main thread.
        var tries = 0
        while (service == null && tries++ < 5) Thread.sleep(100)
        return try {
            when (service?.state) {
                0 -> RouteState.DEFAULT
                1 -> RouteState.SPEAKER
                else -> RouteState.UNKNOWN
            }
        } catch (_: Throwable) {
            RouteState.UNKNOWN
        }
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
