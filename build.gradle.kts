// =====================================================================
// build.gradle.kts  (project ROOT folder)
// WHAT: Declares WHICH build plugins the project uses and their VERSIONS.
// NOTE: "apply false" means "load the plugin, but don't use it here".
//       The real use happens in app/build.gradle.kts.
//
// LITERT-LM UPDATE:
//   litertlm-android:0.18.0 carries Kotlin 2.4.0 metadata and requires
//   Kotlin 2.3+. Updated Kotlin & Compose compiler to 2.3.0, KSP to
//   2.3.4, and AGP to 8.13.0 (requires Gradle 8.13+ in build.yml).
// =====================================================================

plugins {
    id("com.android.application") version "8.13.0" apply false
    id("org.jetbrains.kotlin.android") version "2.3.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.0" apply false
    id("com.google.devtools.ksp") version "2.3.4" apply false
}