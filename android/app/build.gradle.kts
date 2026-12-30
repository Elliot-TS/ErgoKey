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
    environment("ANDROID_NDK_HOME", ndkDir)
    commandLine("cargo", "ndk", "-t", "arm64-v8a", "-t", "x86_64", "-o", jniLibsOut.get().asFile.absolutePath,
        "build", "-p", "ergokey-ffi")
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
