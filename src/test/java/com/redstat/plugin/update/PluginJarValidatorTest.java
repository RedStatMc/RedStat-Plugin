package com.redstat.plugin.update;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PluginJarValidatorTest {

    @TempDir
    Path tempDir;

    @Test
    void acceptsAShadedJarForTheExpectedReleaseVersion() throws Exception {
        Path jar = TestJars.write(tempDir.resolve("redstat-1.3.0-all.jar"), "1.3.0");

        PluginJarInfo info = PluginJarValidator.redstat()
                .validate(jar, ReleaseVersion.parse("v1.3.0"));

        assertEquals("Redstat", info.name());
        assertEquals("1.3.0", info.version());
        assertEquals(TestJars.MAIN, info.main());
    }

    @Test
    void rejectsAVersionThatDoesNotMatchTheRelease() throws Exception {
        Path jar = TestJars.write(tempDir.resolve("redstat-1.2.0-all.jar"), "1.2.0");

        UpdateException error = assertThrows(UpdateException.class,
                () -> PluginJarValidator.redstat().validate(jar, ReleaseVersion.parse("1.3.0")));

        assertTrue(error.getMessage().contains("version 1.2.0"));
        assertTrue(error.getMessage().contains("not changed"));
    }

    @Test
    void rejectsUnshadedAndIncompleteJars() throws Exception {
        Path unshaded = TestJars.write(tempDir.resolve("unshaded.jar"),
                "Redstat", TestJars.MAIN, "1.3.0", true, false);
        UpdateException unshadedError = assertThrows(UpdateException.class,
                () -> PluginJarValidator.redstat().validate(unshaded, ReleaseVersion.parse("1.3.0")));
        assertTrue(unshadedError.getMessage().contains("shaded Gson"));

        Path missingMain = TestJars.write(tempDir.resolve("missing-main.jar"),
                "Redstat", TestJars.MAIN, "1.3.0", false, true);
        UpdateException mainError = assertThrows(UpdateException.class,
                () -> PluginJarValidator.redstat().validate(missingMain, ReleaseVersion.parse("1.3.0")));
        assertTrue(mainError.getMessage().contains("class"));

        Path wrongMain = TestJars.write(tempDir.resolve("wrong-main.jar"),
                "Redstat", "com.example.OtherPlugin", "1.3.0", true, true);
        UpdateException wrongMainError = assertThrows(UpdateException.class,
                () -> PluginJarValidator.redstat().validate(wrongMain, ReleaseVersion.parse("1.3.0")));
        assertTrue(wrongMainError.getMessage().contains("main class"));
    }

    @Test
    void rejectsFilesThatAreNotJars() throws Exception {
        Path text = Files.writeString(tempDir.resolve("not-a-jar.jar"),
                "definitely not a jar", StandardCharsets.UTF_8);

        UpdateException error = assertThrows(UpdateException.class,
                () -> PluginJarValidator.redstat().validate(text, ReleaseVersion.parse("1.3.0")));

        assertTrue(error.getMessage().contains("not a jar"));
        assertTrue(error.getMessage().contains("not changed"));
    }
}
