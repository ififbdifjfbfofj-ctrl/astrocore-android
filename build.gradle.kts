// AGP 9.5 includes built-in Kotlin (KGP 2.2.10+); do NOT apply org.jetbrains.kotlin.android.
// The Compose compiler plugin version aligns the built-in Kotlin Gradle plugin to 2.5.0.
plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
}
