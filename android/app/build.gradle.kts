import java.util.Properties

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

// Build the Rust core for Android, then generate the Kotlin bindings from the host build.
val cargoNdk = tasks.register<Exec>("cargoNdk") {
    inputs.files(coreSources)
    outputs.dir(jniLibsOut)
    workingDir = coreDir
    inputs.property("rustRelease", providers.gradleProperty("rustRelease").isPresent)
    environment("ANDROID_NDK_HOME", ndkDir)
    // Compiled libraries embed source paths (the compiler's working directory is recorded in
    // debug info); strip the home folder (it can contain a user name) and the repository.
    // Later flags win, so the repository comes after the home folder.
    // Encoded flags are split on a control character, so paths with spaces work.
    val home = System.getProperty("user.home")
    environment("CARGO_ENCODED_RUSTFLAGS", listOf("--remap-path-prefix=$home=/home",
        "--remap-path-prefix=${repoRoot.canonicalPath}=/ergokey").joinToString("\u001f"))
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
    from(File(repoRoot, "lexicon")) { include("en.txt") }
    into(layoutAssets)
}

android {
    namespace = "dev.ergokey"
    compileSdk = 35
    // EditorInfo is a plain data holder but its constructor is stubbed in android.jar; this lets the
    // field tests build one. It also makes other unmocked Android calls return 0 or null, so tests of
    // views or services need Robolectric or an instrumented test instead.
    testOptions { unitTests.isReturnDefaultValues = true }

    defaultConfig {
        applicationId = "dev.ergokey"
        minSdk = 30
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    // A release is signed with the key in android/keystore.properties (kept out of git, see docs/releasing.md).
    // Without that file it is signed with the debug key, which is fine for installing with adb on a few phones but
    // means a later update must be built on the same machine; a phone refuses an update signed with another key.
    val keyProps = Properties().apply {
        rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
    }
    signingConfigs {
        if (keyProps.containsKey("storeFile")) create("release") {
            fun need(name: String) = keyProps.getProperty(name) ?: throw GradleException("keystore.properties is missing $name")
            storeFile = rootProject.file(need("storeFile")) // a relative path is taken from the android/ folder
            storePassword = need("storePassword")
            keyAlias = need("keyAlias")
            keyPassword = need("keyPassword")
        }
    }
    buildTypes {
        release {
            // Not minified: the core is called through JNA, which finds its classes by name.
            isMinifyEnabled = false
            val key = signingConfigs.findByName("release")
            if (key == null) logger.warn("ErgoKey: no android/keystore.properties, so the release is signed with the DEBUG key (see docs/releasing.md).")
            signingConfig = key ?: signingConfigs.getByName("debug")
        }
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
    testImplementation("junit:junit:4.13.2")
}

tasks.named("preBuild") { dependsOn(buildCore, copyLayouts) }
