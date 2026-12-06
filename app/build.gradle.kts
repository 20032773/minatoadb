import org.gradle.internal.os.OperatingSystem
import java.io.File

plugins {
    id("com.android.application")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val keyStoreDefined = project.hasProperty("signingStoreLocation") &&
    project.hasProperty("signingStorePassword") &&
    project.hasProperty("signingKeyAlias") &&
    project.hasProperty("signingKeyPassword")

repositories {
    maven {
        url = uri("https://jitpack.io")
    }
}

android {
    androidResources {
        generateLocaleConfig = true
    }
    compileSdk = 37
    ndkVersion = "30.0.16248370"
    namespace = "org.adaway"

    defaultConfig {
        // MinatoADB: installed alongside the original AdAway (org.adaway)
        applicationId = "com.minatoadb"
        minSdk = 31
        targetSdk = 37
        versionCode = libs.versions.appCode.get().toInt()
        versionName = libs.versions.appName.get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    if (keyStoreDefined) {
        println("Found signature properties in gradle.properties. Build will be signed.")
        signingConfigs {
            create("release") {
                storeFile = file(project.property("signingStoreLocation").toString())
                storePassword = project.property("signingStorePassword").toString()
                keyAlias = project.property("signingKeyAlias").toString()
                keyPassword = project.property("signingKeyPassword").toString()
            }
        }
        buildTypes {
            debug {
                signingConfig = signingConfigs.getByName("release")
            }
            release {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    } else {
        buildTypes {
            release {
                // Personal build: fall back to the local debug keystore so upgrades over 7.0/7.1 keep data
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    lint {
        disable += "MissingTranslation"
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
}

dependencies {
    // Native modules
    implementation(project(":tcpdump"))

    // AndroidX core & lifecycle
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.activity:activity:1.13.0")
    implementation("androidx.annotation:annotation:1.11.0")
    implementation("androidx.core:core:1.19.1")
    implementation("androidx.graphics:graphics-shapes:1.1.0")
    implementation("androidx.lifecycle:lifecycle-runtime:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel:2.11.1")
    implementation("androidx.paging:paging-runtime:3.5.3")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    implementation("androidx.room:room-paging:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("com.google.android.material:material:1.14.0")

    // Jetpack Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // Kotlin coroutines
    implementation(libs.kotlinx.coroutines.android)
    // Network related
    implementation(libs.okhttp3.okhttp)
    // Logging related
    implementation(libs.timber)

    // Root related
    implementation(libs.libsu)

    // Test related
    testImplementation(libs.junit)
    testImplementation(libs.json)
    androidTestImplementation(libs.bundles.androidx.test)
    androidTestImplementation(libs.junit)
}

/*
 * Rust DNS core library (dnscore): built with cargo for each Android ABI with the NDK clang,
 * and for the host to run the JVM unit tests.
 */
val dnscoreDir = rootProject.file("dnscore")
val rustJniLibsDir = layout.buildDirectory.dir("rustJniLibs")
val isWindows = OperatingSystem.current().isWindows
val cargoExecutable = File(
    System.getProperty("user.home"),
    ".cargo/bin/cargo" + if (isWindows) ".exe" else ""
).let { if (it.exists()) it.absolutePath else "cargo" }

val allRustTargets = mapOf(
    "arm64-v8a" to ("aarch64-linux-android" to "aarch64-linux-android31"),
    "armeabi-v7a" to ("armv7-linux-androideabi" to "armv7a-linux-androideabi31"),
    "x86" to ("i686-linux-android" to "i686-linux-android31"),
    "x86_64" to ("x86_64-linux-android" to "x86_64-linux-android31"),
)

// Pass -PrustAbis=arm64-v8a during local development to skip building unused ABIs
val selectedAbis = if (project.hasProperty("rustAbis")) {
    project.property("rustAbis").toString()
        .split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSet()
} else {
    allRustTargets.keys
}
val rustTargets = allRustTargets.filterKeys { it in selectedAbis }

val ndkHostTag = when {
    isWindows -> "windows-x86_64"
    OperatingSystem.current().isMacOsX -> "darwin-x86_64"
    else -> "linux-x86_64"
}

val cargoBuildAndroid = tasks.register("cargoBuildAndroid")
rustTargets.forEach { (abi, targets) ->
    val (rustTarget, clangTarget) = targets
    val taskSuffix = abi.replace(Regex("[^A-Za-z0-9]"), "").replaceFirstChar { it.uppercaseChar() }
    val buildTask = tasks.register<Exec>("cargoBuild$taskSuffix") {
        workingDir = dnscoreDir
        inputs.dir(File(dnscoreDir, "src"))
        inputs.file(File(dnscoreDir, "Cargo.toml"))
        outputs.file(File(dnscoreDir, "target/$rustTarget/release/libminato_dns.so"))
        commandLine(cargoExecutable, "build", "--release", "--target", rustTarget)
        val envTarget = rustTarget.uppercase().replace("-", "_")
        doFirst {
            var clang = androidComponents.sdkComponents.ndkDirectory.get().asFile.toPath()
                .resolve("toolchains/llvm/prebuilt/$ndkHostTag/bin/clang").toString()
            if (isWindows) {
                clang += ".exe"
            }
            environment("CARGO_TARGET_${envTarget}_LINKER", clang)
            // Link for Android 12 and align the library on 16 KB pages
            environment(
                "CARGO_TARGET_${envTarget}_RUSTFLAGS",
                "-C link-arg=--target=$clangTarget -C link-arg=-Wl,-z,max-page-size=16384"
            )
        }
    }
    val copyTask = tasks.register<Copy>("copyRustLib$taskSuffix") {
        dependsOn(buildTask)
        from(File(dnscoreDir, "target/$rustTarget/release/libminato_dns.so"))
        into(rustJniLibsDir.map { it.dir(abi) })
    }
    cargoBuildAndroid.configure { dependsOn(copyTask) }
}
android.sourceSets.getByName("main").jniLibs.directories.add(rustJniLibsDir.get().asFile.absolutePath)
tasks.named("preBuild") { dependsOn(cargoBuildAndroid) }

val cargoBuildHost = tasks.register<Exec>("cargoBuildHost") {
    workingDir = dnscoreDir
    inputs.dir(File(dnscoreDir, "src"))
    inputs.file(File(dnscoreDir, "Cargo.toml"))
    outputs.dir(File(dnscoreDir, "target/release"))
    commandLine(cargoExecutable, "build", "--release")
}
tasks.withType<Test>().configureEach {
    dependsOn(cargoBuildHost)
    systemProperty("java.library.path", File(dnscoreDir, "target/release").absolutePath)
    // The tests load the host build of the Rust library
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
