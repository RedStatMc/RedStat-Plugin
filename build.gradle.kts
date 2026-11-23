import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

plugins {
    java
    // Maintained 8.x line of Shadow (same com.github.jengelman.* implementation
    // packages). 8.1.1 bundled ASM 9.4, which cannot read Java 21 class files;
    // 8.3.6 bundles ASM 9.7.1 and is the drop-in Java 21-compatible replacement.
    id("com.gradleup.shadow") version "8.3.6"
}

group = "com.redstat"
version = project.findProperty("version")?.toString() ?: "1.0.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
    withSourcesJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.add("-Xlint:deprecation")
}

tasks.withType<Javadoc>().configureEach {
    options.encoding = "UTF-8"
}

dependencies {
    // Paper API is compile-only: the server supplies it at runtime.
    compileOnly("io.papermc.paper:paper-api:1.21.4-R0.1-SNAPSHOT")

    // Gson is shaded into the final jar with a relocated package.
    implementation("com.google.code.gson:gson:2.11.0")

    // Tests need the Paper API on the classpath for scheduler abstractions.
    testImplementation("io.papermc.paper:paper-api:1.21.4-R0.1-SNAPSHOT")

    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.named<ProcessResources>("processResources") {
    filteringCharset = "UTF-8"
    filesMatching("plugin.yml") {
        expand(mapOf("version" to project.version.toString()))
    }
}

tasks.named<Test>("test") {
    useJUnitPlatform()
    systemProperty("file.encoding", "UTF-8")
    testLogging {
        events("passed", "skipped", "failed")
    }
}

// `check` runs the unit tests (the Java plugin wires this by default; keep it explicit).
tasks.named("check") {
    dependsOn(tasks.named("test"))
}

tasks.named<ShadowJar>("shadowJar") {
    archiveBaseName.set("redstat")
    archiveClassifier.set("all")
    archiveVersion.set(project.version.toString())
    relocate("com.google.gson", "com.redstat.plugin.shaded.gson")
    // The API key and config must never be bundled into the jar.
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
}

tasks.named("build") {
    dependsOn(tasks.named("shadowJar"))
}
