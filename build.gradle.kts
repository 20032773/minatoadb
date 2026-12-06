buildscript {
    repositories {
        google()
    }

    dependencies {
        classpath(libs.gradle)
        // Kotlin compiler used by the built-in Kotlin support of the Android Gradle plugin
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    id("org.sonarqube") version "7.6.0.18749"
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}

allprojects {
    repositories {
        google()
        mavenCentral()
    }
}

sonarqube {
    properties {
        property("sonar.projectKey", "org.adaway")
        property("sonar.organization", "adaway")
        property("sonar.projectName", "AdAway")
        property("sonar.projectVersion", libs.versions.appName.get())
        property("sonar.host.url", "https://sonarcloud.io")
    }
}
