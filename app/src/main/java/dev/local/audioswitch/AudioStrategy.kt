package dev.local.audioswitch

import java.lang.reflect.Method

/**
 * Port of probe/Route.java: pin the media strategy to the speaker through the
 * hidden IAudioService. Reflection only, so nothing from android.media is
 * compiled in. Runs inside the Shizuku user service, where com.android.shell's
 * MODIFY_AUDIO_ROUTING applies.
 */
object AudioStrategy {
    private const val ROLE_OUTPUT = 2
    private const val TYPE_BUILTIN_SPEAKER = 2

    // A2DP, BLE headset, BLE speaker.
    private val HEADSET_TYPES = setOf(8, 26, 27)

    // Strategy 0 (media) only. Measured on V2366GA: each strategy write costs
    // ~170 ms, so pinning the other ten took ~2 s and dragged ringtone, alarm and
    // notifications to the speaker as well.
    private const val STRATEGY_MEDIA = 0

    // Communication use cases (calls, voice chat) ignore strategy preferences on
    // this build and the hidden communication-device call is rejected, so calls
    // are left alone on purpose. The write is the only confirmation: a read-back
    // costs another ~85 ms per call and only catches a silent no-op.
    fun setSpeaker(): Boolean = try {
        val iface = iface()
        val svc = audioService() ?: return false
        val device = device(TYPE_BUILTIN_SPEAKER) ?: return false
        val set = pick(iface, "setPreferredDevicesForStrategy", "setPreferredDeviceForStrategy")
        setStrategy(set, svc, STRATEGY_MEDIA, device)
        true
    } catch (_: Throwable) {
        false
    }

    fun setDefault(): Boolean = try {
        val iface = iface()
        val svc = audioService() ?: return false
        val remove = pick(iface, "removePreferredDevicesForStrategy", "removePreferredDeviceForStrategy")
        remove.invoke(svc, STRATEGY_MEDIA)
        true
    } catch (_: Throwable) {
        false
    }

    /**
     * True when media is currently going to a Bluetooth output. Used only before
     * pinning to the speaker: a pin left behind with no headset silences the next
     * headset connected. Unpinning is always allowed, which is why this must not
     * gate the other direction — once pinned, the media devices list is the speaker.
     *
     * Cannot tell = true, so a reflection mismatch on another ROM never blocks.
     */
    fun mediaOnBluetooth(): Boolean = try {
        val devices = Class.forName("android.media.AudioSystem")
            .getMethod(
                "getDevicesForAttributes",
                Class.forName("android.media.AudioAttributes"),
                Boolean::class.java,
            )
            .invoke(null, mediaAttributes(), false) as? List<*>
        devices?.any { type(it) in HEADSET_TYPES } ?: true
    } catch (_: Throwable) {
        true
    }

    fun current(): RouteState = try {        val iface = iface()
        val svc = audioService() ?: return RouteState.UNKNOWN
        val value = read(iface, svc, STRATEGY_MEDIA)
        when {
            isClear(value) -> RouteState.DEFAULT
            isSpeaker(value) -> RouteState.SPEAKER
            else -> RouteState.UNKNOWN
        }
    } catch (_: Throwable) {
        RouteState.UNKNOWN
    }

    private fun iface(): Class<*> = Class.forName("android.media.IAudioService")

    /** USAGE_MEDIA attributes, built reflectively because AudioManager is not around here. */
    private fun mediaAttributes(): Any {
        val builder = Class.forName("android.media.AudioAttributes\$Builder").getConstructor().newInstance()
        builder.javaClass.getMethod("setUsage", Int::class.java).invoke(builder, 1)
        return builder.javaClass.getMethod("build").invoke(builder)
    }

    private fun audioService(): Any? {
        val sm = Class.forName("android.os.ServiceManager")
        val binder = sm.getMethod("getService", String::class.java).invoke(null, "audio") ?: return null
        val ib = Class.forName("android.os.IBinder")
        val stub = Class.forName("android.media.IAudioService\$Stub")
        return stub.getMethod("asInterface", ib).invoke(null, binder)
    }

    private fun device(type: Int): Any? {
        return try {
            val ctor = Class.forName("android.media.AudioDeviceAttributes")
                .getConstructor(Int::class.java, Int::class.java, String::class.java)
            ctor.isAccessible = true
            ctor.newInstance(ROLE_OUTPUT, type, "")
        } catch (_: Throwable) {
            null
        }
    }

    private fun read(iface: Class<*>, svc: Any, id: Int): Any? {
        val plural = iface.methods.firstOrNull { it.name == "getPreferredDevicesForStrategy" }
        return if (plural != null) {
            plural.invoke(svc, id)
        } else {
            pick(iface, "getPreferredDeviceForStrategy").invoke(svc, id)
        }
    }

    private fun setStrategy(set: Method, svc: Any, id: Int, device: Any) {
        if (set.parameterCount == 2 && set.parameterTypes[1] == List::class.java) {
            set.invoke(svc, id, listOf(device))
        } else {
            set.invoke(svc, id, device)
        }
    }

    private fun isSpeaker(value: Any?): Boolean = when (value) {
        null -> false
        is List<*> -> value.isNotEmpty() && value.all { type(it) == TYPE_BUILTIN_SPEAKER }
        else -> type(value) == TYPE_BUILTIN_SPEAKER
    }

    private fun isClear(value: Any?): Boolean = when (value) {
        null -> true
        is List<*> -> value.isEmpty()
        else -> false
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
