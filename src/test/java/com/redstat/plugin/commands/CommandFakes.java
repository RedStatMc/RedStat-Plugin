package com.redstat.plugin.commands;

import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

/** JDK dynamic-proxy fakes for {@link CommandSender} and {@link Plugin} (no server needed). */
public final class CommandFakes {

    private CommandFakes() {
    }

    /** Captures outgoing messages and a set of granted permissions. */
    public static final class Sender implements InvocationHandler {
        private final Set<String> permissions = new HashSet<>();
        private final List<String> messages = new ArrayList<>();

        public Sender permit(String... perms) {
            permissions.addAll(Arrays.asList(perms));
            return this;
        }

        public List<String> messages() {
            return List.copyOf(messages);
        }

        public String text() {
            return String.join("\n", messages);
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            return switch (method.getName()) {
                case "hasPermission" -> permissions.contains(String.valueOf(args[0]));
                case "isOp" -> permissions.contains("redstat.admin");
                case "sendMessage" -> {
                    if (args != null && args.length > 0) {
                        if (args[0] instanceof String s) {
                            messages.add(s);
                        } else if (args[0] instanceof String[] arr) {
                            messages.addAll(Arrays.asList(arr));
                        }
                    }
                    yield null;
                }
                case "getName", "getDisplayName" -> "Tester";
                case "toString" -> "FakeSender";
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default -> defaultValue(method.getReturnType());
            };
        }
    }

    public static CommandSender sender(Sender handler) {
        return (CommandSender) Proxy.newProxyInstance(
                CommandSender.class.getClassLoader(), new Class<?>[]{CommandSender.class}, handler);
    }

    /** Minimal Plugin fake that counts saves and reloads. */
    public static final class Plug implements InvocationHandler {
        private final FileConfiguration config;
        private final Path dataFolder;
        private final Logger logger = Logger.getLogger("redstat-cmd-test-" + System.nanoTime());

        final AtomicInteger saves = new AtomicInteger();
        final AtomicInteger reloads = new AtomicInteger();

        private Plug(FileConfiguration config, Path dataFolder) {
            this.config = config;
            this.dataFolder = dataFolder;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            return switch (method.getName()) {
                case "getConfig" -> config;
                case "saveConfig" -> {
                    saves.incrementAndGet();
                    yield null;
                }
                case "reloadConfig" -> {
                    reloads.incrementAndGet();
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
            };
        }
    }

    public static Plug plug(FileConfiguration config, Path dataFolder) {
        return new Plug(config, dataFolder);
    }

    public static Plugin plugin(Plug handler) {
        return (Plugin) Proxy.newProxyInstance(
                Plugin.class.getClassLoader(), new Class<?>[]{Plugin.class}, handler);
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
