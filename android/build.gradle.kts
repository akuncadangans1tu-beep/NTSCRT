// Top-level build file for NTSCRT for Android.
// The Mac app (Swift) and the Windows app (Rust, in port/) don't use anything here.
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.20" apply false
}
