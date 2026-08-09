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

group = "com.zalithvoxy"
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

    // Voxy itself, to resolve the mixin targets. The patched jar is used only
    // because it is the copy we keep; its class signatures are identical to the
    // unpatched release, which is what this mod is meant to run against.
    compileOnly(files("../prebuilt/voxy-0.2.18-beta-26.1.2-androidfix.jar"))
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
