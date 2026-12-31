pluginManagement {
    val flutterSdkPath = java.util.Properties().run {
        file("local.properties").inputStream().use { load(it) }
        requireNotNull(getProperty("flutter.sdk")) { "Missing flutter.sdk in local.properties" }
    }
    includeBuild("$flutterSdkPath/packages/flutter_tools/gradle")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("dev.flutter.flutter-plugin-loader") version "1.0.0"
    id("com.android.application") version "8.9.1" apply false
    id("org.jetbrains.kotlin.android") version "2.1.0" apply false
}

include(":app")
