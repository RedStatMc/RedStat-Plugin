package com.redstat.plugin.testutil;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

/**
 * Minimal {@link Plugin} test double built with a JDK dynamic proxy. Avoids
 * needing a running server (or a bytecode agent) for unit tests.
 */
public final class PluginFakes {

    private PluginFakes() {
    }

    public static Plugin plugin(FileConfiguration config, Path dataFolder, AtomicInteger saveCount) {
        Logger logger = Logger.getLogger("redstat-test-" + System.nanoTime());
        return (Plugin) Proxy.newProxyInstance(
                Plugin.class.getClassLoader(),
                new Class<?>[]{Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getConfig" -> config;
                    case "saveConfig" -> {
                        if (saveCount != null) {
                            saveCount.incrementAndGet();
                        }
                        yield null;
                    }
                    case "getDataFolder" -> dataFolder.toFile();
                    case "getLogger" -> logger;
                    case "isEnabled" -> true;
                    case "getName" -> "RedstatTest";
                    case "toString" -> "FakePlugin";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> defaultValue(method.getReturnType());
                });
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == double.class) return 0d;
        if (type == float.class) return 0f;
        if (type == short.class) return (short) 0;
        if (type == byte.class) return (byte) 0;
        if (type == char.class) return '\0';
        return null;
    }
}
