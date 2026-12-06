import com.android.build.gradle.internal.tasks.LibraryJniLibsTask
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

plugins {
    id("com.android.library")
}

android {
    sourceSets {
        getByName("main") {
            jniLibs.directories.add("libs")
        }
    }

    compileSdk = 37
    ndkVersion = "30.0.16248370"
    namespace = "org.adaway.libpcap"

    defaultConfig {
        minSdk = 31
    }

    externalNativeBuild {
        ndkBuild {
            path = file("jni/Android.mk")
        }
    }
}

val renameJniLibAsExecutable = tasks.register<Copy>("renameJniLibAsExecutable") {
    val flavor = if (gradle.startParameter.taskRequests.toString().contains("debug", ignoreCase = true)) {
        "debug"
    } else {
        "release"
    }
    val buildFolder = layout.buildDirectory.dir("intermediates/ndkBuild/$flavor/obj/local")

    dependsOn(":${project.name}:externalNativeBuild${flavor.replaceFirstChar { it.uppercaseChar() }}")

    from(buildFolder) {
        exclude("**/objs")
        exclude("**/objs-debug")
        exclude("**/*.a")
        exclude("**/*.d")
        exclude("**/*.o")
        exclude("**/*.so")
        exclude("**/*.txt")
    }

    into(buildFolder)
    rename("(.+)", "lib\$1_exec.so")

    eachFile {
        println("Replacing $path from $flavor ndkBuild directory")
    }
}

tasks.withType<LibraryJniLibsTask>().configureEach {
    dependsOn(renameJniLibAsExecutable)
    doLast {
        val flavor = if (name.lowercase().contains("debug")) "debug" else "release"
        val objFolder = layout.buildDirectory.dir("intermediates/ndkBuild/$flavor/obj/local").get().asFile
        val outFolder = outputDirectory.get().asFile
        objFolder.listFiles()?.filter { it.isDirectory }?.forEach { abiDir ->
            abiDir.listFiles()?.filter { it.name.matches(Regex("lib.+_exec\\.so")) }?.forEach { executable ->
                val target = File(outFolder, "${abiDir.name}/${executable.name}")
                if (target.parentFile.isDirectory) {
                    Files.copy(executable.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    println("Packaging ${abiDir.name}/${executable.name} (${executable.length()} bytes) in $name")
                }
            }
        }
    }
}
