package io.github.siiart.cryptpacket.fabric.common;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Registers the encryption line as an entry of the F3 screen, which the game has from 1.21.9: players choose in F3+F6
 * whether it shows with F3, always or never.
 *
 * <p>The game has no API for this on Fabric, the 1.21.x modules compile against a version without these classes, and
 * the names at run time differ between loaders and releases, so everything is reached by reflection.
 */
public final class DebugEntries {

    /** The names a class or member may have at run time: intermediary (Fabric up to 1.21.11) and Minecraft's own. */
    public record Names(List<String> entries, List<String> entry, List<String> status, List<String> addPriorityLine) {
    }

    private static final String DEBUG = "net.minecraft.client.gui.components.debug.";

    public static final Names GAME = new Names(
            List.of("net.minecraft.class_11631", DEBUG + "DebugScreenEntries"),
            List.of("net.minecraft.class_11632", DEBUG + "DebugScreenEntry"),
            List.of("net.minecraft.class_11635", DEBUG + "DebugScreenEntryStatus"),
            List.of("method_72745", "addPriorityLine"));

    // Constant names, which stay as they are in every mapping; the second is that of 1.21.9 and 1.21.10.
    private static final List<String> WITH_F3 = List.of("IN_OVERLAY", "IN_F3");
    // The entries are listed by path: this one comes after the game version, where the line has always been.
    private static final String PATH = "network_encryption";

    private final Names names;
    private final ClassLoader loader;
    private final Supplier<Optional<String>> line;

    private Object id;
    private Object entry;
    private Object withF3;
    private boolean failed;

    public DebugEntries(Names names, ClassLoader loader, Supplier<Optional<String>> line) {
        this.names = names;
        this.loader = loader;
        this.line = line;
    }

    /** Whether this game has debug screen entries, so that the line must not be drawn in any other way. */
    public boolean gameHasEntries() {
        return find(names.entries()) != null;
    }

    /**
     * To be called before the game's list of entries is rebuilt, which it is after every change of profile: registers
     * the entry and, when the list says nothing about it, shows it with F3. A choice the player made is kept.
     */
    public synchronized void onRebuild(Object entryList) {
        if (failed) {
            return;
        }
        try {
            Map<Object, Object> registry = registry();
            if (entry == null) {
                create(registry);
            }
            registry.putIfAbsent(id, entry);
            statuses(entryList).putIfAbsent(id, withF3);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed = true;
            System.getLogger("cryptpacket").log(System.Logger.Level.WARNING,
                    "CryptPacket's line on the F3 screen is not available in this game version", e);
        }
    }

    private Class<?> find(List<String> candidates) {
        for (String name : candidates) {
            try {
                return Class.forName(name, false, loader);
            } catch (ClassNotFoundException e) {
                // the next name
            }
        }
        return null;
    }

    private Class<?> required(List<String> candidates) throws ClassNotFoundException {
        Class<?> found = find(candidates);
        if (found == null) {
            throw new ClassNotFoundException(candidates.toString());
        }
        return found;
    }

    // The registry is the one map the game can add to: what it offers to other code are copies.
    @SuppressWarnings("unchecked")
    private Map<Object, Object> registry() throws ReflectiveOperationException {
        for (Field field : required(names.entries()).getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && Map.class.isAssignableFrom(field.getType())) {
                field.setAccessible(true);
                if (field.get(null) instanceof java.util.HashMap<?, ?> map) {
                    return (Map<Object, Object>) map;
                }
            }
        }
        throw new NoSuchFieldException("registry of debug entries");
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, Object> statuses(Object entryList) throws ReflectiveOperationException {
        for (Field field : entryList.getClass().getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers()) && Map.class.isAssignableFrom(field.getType())) {
                field.setAccessible(true);
                return (Map<Object, Object>) field.get(entryList);
            }
        }
        throw new NoSuchFieldException("statuses of debug entries");
    }

    private void create(Map<Object, Object> registry) throws ReflectiveOperationException {
        withF3 = statusShownWithF3();
        id = newId(registry.keySet().iterator().next().getClass());
        Class<?> type = required(names.entry());
        Method addLine = addPriorityLine(type);
        InvocationHandler handler = (proxy, method, arguments) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "equals" -> proxy == arguments[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> "CryptPacket debug entry";
                };
            }
            // The methods are told apart by their parameters, which their names at run time do not change.
            if (method.getParameterCount() == 4) {
                Optional<String> text = line.get();
                if (text.isPresent()) {
                    addLine.invoke(arguments[0], text.get());
                }
                return null;
            }
            // isAllowed: shown with reduced debug information too, as it says nothing about the world.
            if (method.getReturnType() == boolean.class) {
                return true;
            }
            return InvocationHandler.invokeDefault(proxy, method, arguments);
        };
        entry = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler);
    }

    private Object statusShownWithF3() throws ReflectiveOperationException {
        for (Object constant : required(names.status()).getEnumConstants()) {
            if (WITH_F3.contains(((Enum<?>) constant).name())) {
                return constant;
            }
        }
        throw new NoSuchFieldException("status of an entry shown with F3");
    }

    // The game's factory for a name, whatever it is called here: a static method from namespace and path.
    private static Object newId(Class<?> type) throws ReflectiveOperationException {
        for (Method method : type.getMethods()) {
            if (Modifier.isStatic(method.getModifiers()) && method.getReturnType() == type
                    && List.of(method.getParameterTypes()).equals(List.of(String.class, String.class))) {
                return method.invoke(null, "cryptpacket", PATH);
            }
        }
        throw new NoSuchMethodException("factory of " + type.getName());
    }

    // The type of the display method's first parameter offers the method that adds a line.
    private Method addPriorityLine(Class<?> entryType) throws ReflectiveOperationException {
        for (Method method : entryType.getMethods()) {
            if (method.getParameterCount() == 4) {
                for (String name : names.addPriorityLine()) {
                    try {
                        return method.getParameterTypes()[0].getMethod(name, String.class);
                    } catch (NoSuchMethodException e) {
                        // the next name
                    }
                }
            }
        }
        throw new NoSuchMethodException("method adding a debug line");
    }
}
