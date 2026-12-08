import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

/**
 * Shell-side probe for AOSP audio routing. Runs as uid 2000 via app_process,
 * so com.android.shell's audio permissions apply. Reflection only.
 *
 *   Route status           media strategy preference (original behaviour)
 *   Route speaker|clear    media strategy only
 *   Route all-status       every accepted strategy id (0..15)
 *   Route all-speaker      force every accepted strategy to the speaker
 *   Route all-clear        drop every override
 *   Route call-on|call-off setSpeakerphoneOn on the audio service
 *   Route telecom-speaker|telecom-default  Telecom setAudioRoute
 */
public class Route {
    static final int STRATEGY_MEDIA = 0;
    static final int ROLE_OUTPUT = 2;
    static final int TYPE_BUILTIN_SPEAKER = 2;
    static final int ROUTE_SPEAKER = 4;
    static final int ROUTE_BLUETOOTH = 2;

    public static void main(String[] args) {
        try {
            run(args);
        } catch (Throwable t) {
            System.out.println("ERR " + t);
            Throwable c = t.getCause() != null ? t.getCause() : t;
            if (c != t) System.out.println("CAUSE " + c);
            c.printStackTrace(System.out);
        }
    }

    static void run(String[] a) throws Exception {
        String cmd = a.length > 0 ? a[0] : "status";
        switch (cmd) {
            case "all-status":
                all("status");
                break;
            case "all-speaker":
                all("speaker");
                break;
            case "all-clear":
                all("clear");
                break;
            case "call-on":
                call(true);
                break;
            case "call-off":
                call(false);
                break;
            case "comm-speaker":
                comm(true);
                break;
            case "comm-clear":
                comm(0);
                break;
            case "comm-earpiece":
                comm(1);
                break;
            case "mode-comm":
                mode(3);
                break;
            case "mode-normal":
                mode(0);
                break;
            case "telecom-speaker":
                telecom(ROUTE_SPEAKER);
                break;
            case "telecom-default":
                telecom(ROUTE_BLUETOOTH);
                break;
            case "methods":
                methods();
                break;
            case "status":
                media(null);
                break;
            case "speaker":
                media(device());
                break;
            case "clear":
                media(null);
                break;
            default:
                System.out.println("unknown command: " + cmd);
        }
    }

    /** read / apply / clear the preference on every strategy id that answers. */
    static void all(String mode) throws Exception {
        Object svc = audioService();
        Class<?> iface = Class.forName("android.media.IAudioService");
        Object device = device();
        for (int id = 0; id <= 15; id++) {
            String current;
            try {
                current = String.valueOf(readStrategy(iface, svc, id));
            } catch (Throwable t) {
                continue; // id not a strategy on this build
            }
            if (mode.equals("status")) {
                System.out.println("strategy " + id + " = " + current);
                continue;
            }
            String result;
            try {
                if (mode.equals("clear")) {
                    pick(iface, "removePreferredDevicesForStrategy",
                            "removePreferredDeviceForStrategy").invoke(svc, id);
                } else {
                    setStrategy(iface, svc, id, device);
                }
                Thread.sleep(50);
                result = String.valueOf(readStrategy(iface, svc, id));
            } catch (Throwable t) {
                result = "ERR " + root(t);
            }
            System.out.println("strategy " + id + ": before=" + current + " after=" + result);
        }
    }

    static void media(Object dev) throws Exception {
        Object svc = audioService();
        Class<?> iface = Class.forName("android.media.IAudioService");
        if (dev != null) {
            setStrategy(iface, svc, STRATEGY_MEDIA, dev);
        } else {
            pick(iface, "removePreferredDevicesForStrategy",
                    "removePreferredDeviceForStrategy").invoke(svc, STRATEGY_MEDIA);
        }
        Thread.sleep(400);
        System.out.println("strategy 0 = " + readStrategy(iface, svc, STRATEGY_MEDIA));
    }

    static void call(boolean on) throws Exception {
        Object svc = audioService();
        Class<?> iface = Class.forName("android.media.IAudioService");
        try {
            Method m = pick(iface, "setSpeakerphoneOn");
            Object[] args = m.getParameterCount() == 3
                    ? new Object[]{null, on, attributionSource()}
                    : new Object[]{on};
            m.invoke(svc, args);
            Thread.sleep(200);
            Object read = pick(iface, "isSpeakerphoneOn").invoke(svc);
            System.out.println("setSpeakerphoneOn(" + on + ") ok, isSpeakerphoneOn=" + read);
        } catch (Throwable t) {
            System.out.println("setSpeakerphoneOn failed: " + root(t));
        }
    }

    static void comm(boolean speaker) throws Exception {
        comm(speaker ? TYPE_BUILTIN_SPEAKER : 0);
    }

    static void comm(int type) throws Exception {
        Object svc = audioService();
        Class<?> iface = Class.forName("android.media.IAudioService");
        try {
            Method m = pick(iface, "setCommunicationDevice");
            m.invoke(svc, null, type == 0 ? null : device(type), attributionSource());
            Thread.sleep(200);
            Object read = pick(iface, "getCommunicationDevice").invoke(svc);
            System.out.println("setCommunicationDevice(type=" + type + ") ok, now=" + read);
        } catch (Throwable t) {
            System.out.println("setCommunicationDevice failed: " + root(t));
        }
    }

    static Object attributionSource() throws Exception {
        Class<?> c = Class.forName("android.content.AttributionSource");
        try {
            return c.getMethod("myAttributionSource").invoke(null);
        } catch (Throwable ignored) {
        }
        // AttributionSource.Builder(uid) is the public path on newer builds.
        Class<?> b = Class.forName("android.content.AttributionSource$Builder");
        Object builder = b.getConstructor(int.class).newInstance(2000);
        return b.getMethod("build").invoke(builder);
    }

    static void mode(int m) throws Exception {
        Object svc = audioService();
        Class<?> iface = Class.forName("android.media.IAudioService");
        try {
            Method set = pick(iface, "setMode");
            if (set.getParameterCount() == 3) {
                set.invoke(svc, m, null, "com.android.shell");
            } else if (set.getParameterCount() == 2) {
                set.invoke(svc, m, attributionSource());
            } else {
                set.invoke(svc, m);
            }
            Thread.sleep(300);
            Object read = pick(iface, "getMode").invoke(svc);
            System.out.println("setMode(" + m + ") ok, getMode=" + read);
        } catch (Throwable t) {
            System.out.println("setMode failed: " + root(t));
        }
    }

    static void telecom(int route) throws Exception {        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            Object binder = sm.getMethod("getService", String.class)
                    .invoke(null, "telecom");
            if (binder == null) throw new IllegalStateException("no telecom service");
            Class<?> ib = Class.forName("android.os.IBinder");
            Class<?> stub = Class.forName("com.android.internal.telecom.ITelecomService$Stub");
            Object svc = stub.getMethod("asInterface", ib).invoke(null, binder);
            Method m = pick(stub, "setAudioRoute");
            m.invoke(svc, route);
            System.out.println("telecom setAudioRoute(" + route + ") ok");
        } catch (Throwable t) {
            System.out.println("telecom setAudioRoute failed: " + root(t));
        }
    }

    static void methods() throws Exception {
        try {
            Class<?> w = Class.forName("android.view.accessibility.AccessibilityWindowInfo");
            for (Method m : w.getMethods()) {
                if (m.getName().toLowerCase().contains("visib")) {
                    System.out.println("window: " + m);
                }
            }
        } catch (Throwable t) {
            System.out.println("window: " + root(t));
        }
        Class<?> iface = Class.forName("android.media.IAudioService");
        for (Method m : iface.getMethods()) {
            String n = m.getName().toLowerCase();
            if (n.contains("speakerphone") || n.contains("communicationdevice")
                    || n.endsWith("mode")) {
                System.out.println("audio: " + m);
            }
        }
        for (String cls : new String[]{
                "com.android.internal.telecom.ITelecomService",
                "com.android.internal.telecom.ITelecomService$Stub"}) {
            try {
                Class<?> c = Class.forName(cls);
                for (Method m : c.getMethods()) {
                    if (m.getName().toLowerCase().contains("audioroute")) {
                        System.out.println("telecom: " + m);
                    }
                }
            } catch (Throwable t) {
                System.out.println(cls + ": " + root(t));
            }
        }
    }

    static Object readStrategy(Class<?> iface, Object svc, int id) throws Exception {
        Method plural = null;
        for (Method m : iface.getMethods()) {
            if (m.getName().equals("getPreferredDevicesForStrategy")) plural = m;
        }
        if (plural != null) return plural.invoke(svc, id);
        return pick(iface, "getPreferredDeviceForStrategy").invoke(svc, id);
    }

    static void setStrategy(Class<?> iface, Object svc, int id, Object device)
            throws Exception {
        Method m = pick(iface, "setPreferredDevicesForStrategy",
                "setPreferredDeviceForStrategy");
        if (m.getParameterCount() == 2 && m.getParameterTypes()[1] == List.class) {
            m.invoke(svc, id, Collections.singletonList(device));
        } else {
            m.invoke(svc, id, device);
        }
    }

    static String root(Throwable t) {
        Throwable c = t;
        while (c.getCause() != null) c = c.getCause();
        return c.getClass().getSimpleName() + ": " + c.getMessage();
    }

    static Object audioService() throws Exception {
        Class<?> sm = Class.forName("android.os.ServiceManager");
        Object binder = sm.getMethod("getService", String.class)
                .invoke(null, "audio");
        if (binder == null) throw new IllegalStateException("no audio service");
        Class<?> ib = Class.forName("android.os.IBinder");
        Class<?> stub = Class.forName("android.media.IAudioService$Stub");
        return stub.getMethod("asInterface", ib).invoke(null, binder);
    }

    static Object device() throws Exception { return device(TYPE_BUILTIN_SPEAKER); }

    static Object device(int type) throws Exception {
        Class<?> ada = Class.forName("android.media.AudioDeviceAttributes");
        for (Constructor<?> c : ada.getConstructors()) {
            Class<?>[] p = c.getParameterTypes();
            if (p.length == 3 && p[0] == int.class && p[1] == int.class
                    && p[2] == String.class) {
                c.setAccessible(true);
                return c.newInstance(ROLE_OUTPUT, type, "");
            }
        }
        throw new IllegalStateException("no (int,int,String) ctor on " + ada);
    }

    static Method pick(Class<?> iface, String... names) {
        for (String n : names) {
            for (Method m : iface.getMethods()) {
                if (m.getName().equals(n)) return m;
            }
        }
        throw new IllegalStateException("none of " + String.join("/", names)
                + " on " + iface);
    }
}



