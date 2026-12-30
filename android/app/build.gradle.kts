import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.PosixFilePermissions

plugins {
    id("com.android.application")
}

val repoRoot = rootDir.parentFile
val coreDir = File(repoRoot, "core")
val ffiOut = layout.buildDirectory.dir("generated/ffi")
val jniLibsOut = ffiOut.map { it.dir("jniLibs") }
val kotlinOut = ffiOut.map { it.dir("kotlin") }
val layoutAssets = layout.buildDirectory.dir("generated/layoutAssets")

val sdkDir = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
    ?: "${System.getProperty("user.home")}/Android/Sdk"

fun versionKey(name: String) = name.split('.').map { it.toIntOrNull() ?: 0 }
val ndkDir: String = System.getenv("ANDROID_NDK_HOME")
    ?: File("$sdkDir/ndk").listFiles()
        ?.filter { it.isDirectory }
        ?.maxWithOrNull { a, b ->
            val x = versionKey(a.name); val y = versionKey(b.name)
            (0 until maxOf(x.size, y.size)).map { (x.getOrElse(it) { 0 }).compareTo(y.getOrElse(it) { 0 }) }
                .firstOrNull { it != 0 } ?: 0
        }?.absolutePath
    ?: throw GradleException("Android NDK not found: install one under $sdkDir/ndk or set ANDROID_NDK_HOME")

val coreSources = fileTree(coreDir) {
    include("**/src/**", "**/Cargo.toml", "Cargo.lock")
    exclude("target/**")
}

// Macros embed the crate's directory in the compiled library, which --remap-path-prefix cannot
// change. Build through a neutral symlink so the shipped library holds no user or folder names.
// The link lives in a private (0700) directory that must belong to the current user, so another
// local user cannot pre-create the path and redirect the build.
val neutralRoot = File("/tmp/ergokey-build/" + repoRoot.canonicalPath.hashCode().toUInt().toString(16))
fun ensureNeutralRoot() {
    val dir = neutralRoot.parentFile.toPath()
    if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
        Files.createDirectories(dir.parent)
        Files.createDirectory(dir, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
    }
    if (Files.isSymbolicLink(dir) || !Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS) ||
        Files.getOwner(dir) != Files.getOwner(File(System.getProperty("user.home")).toPath())
    ) throw GradleException("$dir must be a real directory owned by you; remove it and rebuild")
    val link = neutralRoot.toPath()
    val target = repoRoot.canonicalFile.toPath()
    if (Files.isSymbolicLink(link)) {
        if (Files.readSymbolicLink(link) == target) return
        Files.delete(link)
    } else if (Files.exists(link, LinkOption.NOFOLLOW_LINKS)) {
        throw GradleException("$link exists and is not a link; remove it and rebuild")
    }
    Files.createSymbolicLink(link, target)
}

// Build the Rust core for Android, then generate the Kotlin bindings from the host build.
val cargoNdk = tasks.register<Exec>("cargoNdk") {
    inputs.files(coreSources)
    outputs.dir(jniLibsOut)
    workingDir = File(neutralRoot, "core")
    inputs.property("rustRelease", providers.gradleProperty("rustRelease").isPresent)
    doFirst { ensureNeutralRoot() }
    environment("ANDROID_NDK_HOME", ndkDir)
    // Compiled libraries embed source paths; strip the home folder (it can contain a user name).
    val home = System.getProperty("user.home")
    // Encoded flags are split on a control character, so paths with spaces work.
    environment("CARGO_ENCODED_RUSTFLAGS", listOf("--remap-path-prefix=${neutralRoot.absolutePath}=/ergokey", "--remap-path-prefix=$home=/home").joinToString("\u001f"))
    // -PrustRelease builds the optimised library; use it for every APK that leaves this machine.
    val profile = if (providers.gradleProperty("rustRelease").isPresent) listOf("--release") else emptyList()
    commandLine(listOf("cargo", "ndk", "-t", "arm64-v8a", "-t", "x86_64", "-o", jniLibsOut.get().asFile.absolutePath,
        "build", "--locked", "-p", "ergokey-ffi") + profile)
}
val cargoHost = tasks.register<Exec>("cargoHost") {
    inputs.files(coreSources)
    outputs.dir(File(coreDir, "target/debug"))
    workingDir = coreDir
    commandLine("cargo", "build", "-p", "ergokey-ffi")
}
val buildCore = tasks.register<Exec>("buildCore") {
    dependsOn(cargoNdk, cargoHost)
    inputs.files(coreSources)
    outputs.dir(kotlinOut)
    workingDir = coreDir
    commandLine("cargo", "run", "-q", "-p", "ergokey-ffi", "--bin", "uniffi-bindgen", "--",
        "generate", "--library", "target/debug/libergokey_ffi.so", "--language", "kotlin",
        "--no-format", "--out-dir", kotlinOut.get().asFile.absolutePath)
}

val copyLayouts = tasks.register<Copy>("copyLayouts") {
    from(File(repoRoot, "layouts")) { include("QWERTY.json", "12-key.json") }
    into(layoutAssets)
}

android {
    namespace = "dev.ergokey"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.ergokey"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets.getByName("main") {
        kotlin.directories.add(kotlinOut.get().asFile.absolutePath)
        jniLibs.directories.add(jniLibsOut.get().asFile.absolutePath)
        assets.directories.add(layoutAssets.get().asFile.absolutePath)
    }
}

dependencies {
    implementation("net.java.dev.jna:jna:5.17.0@aar")
}

tasks.named("preBuild") { dependsOn(buildCore, copyLayouts) }
