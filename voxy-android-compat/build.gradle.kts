plugins {
    id("java")
}

/*
 * Fabric mod that makes Voxy survive on Android, replacing the out-of-tree
 * hacks documented in docs/findings.md:
 *
 *   section 4.1  the re-patched Voxy jar (ThreadUtils / libc.so.6)
 *   section 4.7  scripts/fix_voxy_storage.sh (RocksDB default per new world)
 *
 * Deliberately NOT built with fabric-loom. Every mixin target here is a Voxy or
 * LWJGL class, and those names are stable -- no Minecraft class is referenced,
 * so there is nothing to remap. That means no Minecraft download, no mappings,
 * and no dependency on loom supporting this Minecraft version, which matters
 * because 26.1.2 is newer than the tooling generally tracks. If a future mixin
 * ever needs to touch a Minecraft class, this has to move to loom.
 */

group = "in.alexkarl.zalithvoxy"
version = "0.2.0"

repositories {
    mavenCentral()
    maven("https://maven.fabricmc.net/") { name = "FabricMC" }
}

dependencies {
    // Annotations only. At runtime the game supplies its own Mixin and LWJGL;
    // shipping either would be wrong.
    compileOnly("net.fabricmc:sponge-mixin:0.17.3+mixin.0.8.7")
    compileOnly("org.lwjgl:lwjgl:3.4.1")
    // Minecraft ships Gson; needed here only to type Voxy's Serialization.GSON.
    compileOnly("com.google.code.gson:gson:2.11.0")

    // Voxy itself, to resolve the mixin targets.
    //
    // Voxy is All-Rights-Reserved, so no copy is vendored here and none may be
    // redistributed. Supply your own: drop voxy-0.2.18-beta*.jar into
    // ../prebuilt/ (gitignored) or pass -PvoxyJar=/path/to/voxy.jar.
    // compileOnly, so it is needed to compile and never shipped.
    compileOnly(files(voxyJar))
}

/**
 * Resolve the Voxy jar, preferring an explicit -PvoxyJar and otherwise taking
 * whatever Voxy release is sitting in ../prebuilt/. Fails with an actionable
 * message rather than a wall of "cannot find symbol".
 */
val voxyJar: File
    get() {
        (findProperty("voxyJar") as String?)?.let { return file(it) }
        val found = file("../prebuilt").listFiles()
            ?.firstOrNull {
                it.name.startsWith("voxy") && it.name.endsWith(".jar") &&
                    !it.name.contains("android-compat")   // never pick our own output
            }
        return found ?: throw GradleException(
            "Voxy jar not found. Download Voxy 0.2.18-beta and put it in prebuilt/, " +
            "or build with -PvoxyJar=/path/to/voxy.jar. It is not vendored because " +
            "Voxy is All-Rights-Reserved."
        )
    }

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.withType<JavaCompile>().configureEach {
    // Compile against Voxy's class file version 69 (Java 25) but emit release 21
    // bytecode, so the mixin config can stay at compatibilityLevel JAVA_21 --
    // the Mixin version Fabric ships does not accept a higher level.
    options.release.set(21)
}

tasks.jar {
    manifest {
        attributes("Implementation-Version" to project.version)
    }
}
