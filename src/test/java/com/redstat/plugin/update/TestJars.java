package com.redstat.plugin.update;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

/** Builds tiny valid plugin jars for update tests without touching a server. */
final class TestJars {

    static final String MAIN = "com.redstat.plugin.RedstatPlugin";

    private TestJars() {
    }

    static Path write(Path path, String version) throws IOException {
        return write(path, "Redstat", MAIN, version, true, true);
    }

    static Path write(Path path, String name, String main, String version,
                      boolean includeMainClass, boolean includeShadedGson) throws IOException {
        Files.createDirectories(path.toAbsolutePath().getParent());
        try (OutputStream bytes = Files.newOutputStream(path);
             JarOutputStream jar = new JarOutputStream(bytes)) {
            String yaml = "name: " + name + "\n"
                    + "main: " + main + "\n"
                    + "version: '" + version + "'\n"
                    + "api-version: '1.21'\n";
            add(jar, "plugin.yml", yaml.getBytes(StandardCharsets.UTF_8));
            if (includeMainClass) {
                add(jar, main.replace('.', '/') + ".class", new byte[]{1, 2, 3, 4});
            }
            if (includeShadedGson) {
                add(jar, PluginJarValidator.RELOCATED_GSON_ENTRY, new byte[]{5, 6, 7, 8});
            }
        }
        return path;
    }

    private static void add(JarOutputStream jar, String name, byte[] data) throws IOException {
        JarEntry entry = new JarEntry(name);
        entry.setTime(0L);
        jar.putNextEntry(entry);
        jar.write(data);
        jar.closeEntry();
    }
}
