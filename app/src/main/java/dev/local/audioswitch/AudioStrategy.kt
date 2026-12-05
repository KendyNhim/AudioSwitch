package dev.local.audioswitch

import java.lang.reflect.Method

/**
 * Port of probe/Route.java: media strategy routing through the hidden
 * IAudioService, reflection only so nothing from android.media is compiled in.
 * Runs inside the Shizuku user service, where com.android.shell's
 * MODIFY_AUDIO_ROUTING applies.
 */
object AudioStrategy {
    private const val STRATEGY_MEDIA = 0
    private const val ROLE_OUTPUT = 2
    private const val TYPE_BUILTIN_SPEAKER = 2

    fun setSpeaker(): Boolean {
        return try {
            val iface = iface()
            val svc = audioService() ?: return false
            val device = device() ?: return false
            val m = pick(iface, "setPreferredDevicesForStrategy", "setPreferredDeviceForStrategy")
            if (m.parameterCount == 2 && m.parameterTypes[1] == List::class.java) {
                m.invoke(svc, STRATEGY_MEDIA, listOf(device))
            } else {
                m.invoke(svc, STRATEGY_MEDIA, device)
            }
            current() == RouteState.SPEAKER
        } catch (_: Throwable) {
            false
        }
    }

    fun setDefault(): Boolean {
        return try {
            val iface = iface()
            val svc = audioService() ?: return false
            pick(iface, "removePreferredDevicesForStrategy", "removePreferredDeviceForStrategy")
                .invoke(svc, STRATEGY_MEDIA)
            current() == RouteState.DEFAULT
        } catch (_: Throwable) {
            false
        }
    }

    fun current(): RouteState {
        return try {
            val iface = iface()
            val svc = audioService() ?: return RouteState.UNKNOWN
            val plural = iface.methods.firstOrNull { it.name == "getPreferredDevicesForStrategy" }
            if (plural != null) {
                @Suppress("UNCHECKED_CAST")
                val list = plural.invoke(svc, STRATEGY_MEDIA) as? List<Any?> ?: return RouteState.UNKNOWN
                when {
                    list.isEmpty() -> RouteState.DEFAULT
                    list.any { type(it) == TYPE_BUILTIN_SPEAKER } -> RouteState.SPEAKER
                    else -> RouteState.UNKNOWN
                }
            } else {
                val dev = pick(iface, "getPreferredDeviceForStrategy").invoke(svc, STRATEGY_MEDIA)
                when {
                    dev == null -> RouteState.DEFAULT
                    type(dev) == TYPE_BUILTIN_SPEAKER -> RouteState.SPEAKER
                    else -> RouteState.UNKNOWN
                }
            }
        } catch (_: Throwable) {
            RouteState.UNKNOWN
        }
    }

    private fun iface(): Class<*> = Class.forName("android.media.IAudioService")

    private fun audioService(): Any? {
        val sm = Class.forName("android.os.ServiceManager")
        val binder = sm.getMethod("getService", String::class.java).invoke(null, "audio") ?: return null
        val ib = Class.forName("android.os.IBinder")
        val stub = Class.forName("android.media.IAudioService\$Stub")
        return stub.getMethod("asInterface", ib).invoke(null, binder)
    }

    private fun device(): Any? {
        return try {
            val ctor = Class.forName("android.media.AudioDeviceAttributes")
                .getConstructor(Int::class.java, Int::class.java, String::class.java)
            ctor.isAccessible = true
            ctor.newInstance(ROLE_OUTPUT, TYPE_BUILTIN_SPEAKER, "")
        } catch (_: Throwable) {
            null
        }
    }

    private fun type(device: Any?): Int? {
        if (device == null) return null
        return try {
            device.javaClass.getMethod("getType").invoke(device) as? Int
        } catch (_: Throwable) {
            null
        }
    }

    private fun pick(iface: Class<*>, vararg names: String): Method {
        for (name in names) {
            iface.methods.firstOrNull { it.name == name }?.let { return it }
        }
        throw NoSuchMethodException(names.joinToString("/"))
    }
}
