package com.redstat.plugin.testutil;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

/**
 * A {@link Plugin} fake whose {@code saveConfig()} really writes the
 * {@link YamlConfiguration} to {@code <dataFolder>/config.yml}.
 *
 * <p>The foundation's {@code PluginFakes.plugin(...)} only counts saves, which
 * is right for most unit tests but cannot support a config set/save/reload
 * round-trip. This is a separate class (not an edit to that foundation file) so
 * both styles remain available.
 *
 * <p>Like the original, this uses a JDK dynamic proxy — no server, Mockito or
 * bytecode agent needed.
 */
public final class SavingPluginFake {

    private SavingPluginFake() {
    }

    public static Plugin plugin(YamlConfiguration config, Path dataFolder, AtomicInteger saveCount) {
        Logger logger = Logger.getLogger("redstat-config-test-" + System.nanoTime());
        return (Plugin) Proxy.newProxyInstance(
                Plugin.class.getClassLoader(),
                new Class<?>[]{Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getConfig" -> config;
                    case "saveConfig" -> {
                        if (saveCount != null) {
                            saveCount.incrementAndGet();
                        }
                        try {
                            config.save(dataFolder.resolve("config.yml").toFile());
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                        yield null;
                    }
                    case "getDataFolder" -> dataFolder.toFile();
                    case "getLogger" -> logger;
                    case "isEnabled" -> true;
                    case "getName" -> "RedstatConfigTest";
                    case "toString" -> "SavingFakePlugin";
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
