buildscript {
    val gradleParts = gradle.gradleVersion.split(".")
    val gradleMajor = gradleParts.getOrNull(0)?.toIntOrNull() ?: 9
    val gradleMinor = gradleParts.getOrNull(1)?.toIntOrNull() ?: 6
    val agpVersion = if (gradleMajor > 9 || (gradleMajor == 9 && gradleMinor >= 6)) {
        "9.5.3"
    } else {
        "9.1.1"
    }

    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
        maven(url = "https://jitpack.io")
    }
    dependencies {
        classpath("com.android.tools.build:gradle:$agpVersion")
        classpath("org.jetbrains.kotlin.plugin.compose:org.jetbrains.kotlin.plugin.compose.gradle.plugin:2.5.0")
    }
}
