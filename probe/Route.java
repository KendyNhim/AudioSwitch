import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

/**
 * Shell-side probe for AOSP audio strategy routing.
 * Runs as uid 2000 via app_process, so com.android.shell's MODIFY_AUDIO_ROUTING applies.
 * Reflection only: no android.jar needed at compile time.
 *
 *   Route status            show current media strategy preference
 *   Route speaker           force STRATEGY_MEDIA to the built-in speaker
 *   Route clear             drop the override (back to the default device)
 */
public class Route {
    static final int STRATEGY_MEDIA = 0;
    static final int ROLE_OUTPUT = 2;
    static final int TYPE_BUILTIN_SPEAKER = 2;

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
        Object svc = audioService();
        Class<?> iface = Class.forName("android.media.IAudioService");

        if (!cmd.equals("status")) {
            if (cmd.equals("clear")) {
                Method m = pick(iface, "removePreferredDevicesForStrategy",
                        "removePreferredDeviceForStrategy");
                System.out.println("calling " + m.getName());
                m.invoke(svc, STRATEGY_MEDIA);
            } else {
                Object dev = device(TYPE_BUILTIN_SPEAKER);
                Method m = pick(iface, "setPreferredDevicesForStrategy",
                        "setPreferredDeviceForStrategy");
                System.out.println("calling " + m.getName() + " -> " + dev);
                if (m.getParameterCount() == 2
                        && m.getParameterTypes()[1] == List.class) {
                    m.invoke(svc, STRATEGY_MEDIA, Collections.singletonList(dev));
                } else {
                    m.invoke(svc, STRATEGY_MEDIA, dev);
                }
            }
            Thread.sleep(400);
        }
        dump(svc, iface);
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
        throw new IllegalStateException("no (int,int,String) ctor on "
                + ada);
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

    static void dump(Object svc, Class<?> iface) {
        for (String n : new String[]{"getPreferredDevicesForStrategy",
                "getPreferredDeviceForStrategy"}) {
            for (Method m : iface.getMethods()) {
                if (!m.getName().equals(n)) continue;
                try {
                    System.out.println(n + "(0) = "
                            + m.invoke(svc, STRATEGY_MEDIA));
                } catch (Throwable t) {
                    System.out.println(n + " failed: " + t.getCause());
                }
            }
        }
    }
}
