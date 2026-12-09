// =====================================================================
// app/build.gradle.kts  (inside the "app" folder)
// WHAT: Build settings for the app module: app name/ID, Android versions,
//       CPU type, the C++ engine build, and the LIBRARIES (dependencies).
//
// PHASE 2 changes (marked "PHASE 2"): the C++ engine (llama.cpp) is now
// built together with the app using the Android NDK and CMake.
//
// PHASE 3 changes (marked "PHASE 3"): three things were added.
//   1) The KSP plugin is switched on (first block below).
//   2) Room = the database library (SQLite) for chats and messages.
//   3) DataStore = a small saved key/value store for the settings.
//
// PLAY STORE changes (marked "PLAY"): three things, all for Google Play.
//   1) compileSdk and targetSdk are 36 now (was 35). Google Play requires
//      new apps and updates to target Android 16 (API 36).
//   2) 16 KB MEMORY PAGES. Google Play rejects apps with native code
//      (our C++ libraries) that are not built for 16 KB pages. With the
//      NDK 27 we use, this needs the CMake flag
//      -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON (added below).
//   3) RELEASE SIGNING. Google Play wants a SIGNED release file. The
//      signing key is NOT stored in this repo (anybody could read it).
//      It is read from four environment variables that the GitHub
//      workflow will set from GitHub "Secrets" (added in a later step):
//         HAVEN_KEYSTORE_PATH      path of the keystore file
//         HAVEN_KEYSTORE_PASSWORD  password of the keystore
//         HAVEN_KEY_ALIAS          name of the key inside it
//         HAVEN_KEY_PASSWORD       password of the key
//      If these variables are missing (like today's debug build on GitHub)
//      nothing changes: the debug APK builds exactly as before.
// =====================================================================

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")                 // builds the APK
    id("org.jetbrains.kotlin.android")            // Kotlin language
    id("org.jetbrains.kotlin.plugin.compose")     // Jetpack Compose UI
    id("com.google.devtools.ksp")                 // PHASE 3: lets Room write database code
}

// PLAY: the four signing settings, read from the environment.
// System.getenv("NAME") gives the value, or null when it is not set.
val havenKeystorePath: String? = System.getenv("HAVEN_KEYSTORE_PATH")
val havenKeystorePassword: String? = System.getenv("HAVEN_KEYSTORE_PASSWORD")
val havenKeyAlias: String? = System.getenv("HAVEN_KEY_ALIAS")
val havenKeyPassword: String? = System.getenv("HAVEN_KEY_PASSWORD")

// PLAY: true only when ALL four are set. Then release signing is switched on.
val havenCanSign: Boolean =
    !havenKeystorePath.isNullOrBlank() &&
    !havenKeystorePassword.isNullOrBlank() &&
    !havenKeyAlias.isNullOrBlank() &&
    !havenKeyPassword.isNullOrBlank()

android {
    // "namespace" = the code package. Our Kotlin files use this name.
    // The C++ function names (Java_com_haven_chat_...) depend on it too,
    // so never change it.
    namespace = "com.haven.chat"

    // Android version we compile against (newest tools).
    // PLAY: 35 -> 36.
    compileSdk = 36

    // PHASE 2: the NDK (C++ compiler for Android). The workflow installs
    // exactly this version, so both places must say the same number.
    ndkVersion = "27.2.12479018"

    defaultConfig {
        // Unique app ID on the phone. Do not change after installing,
        // or Android treats it as a different app.
        applicationId = "com.haven.chat"

        // Oldest Android the app supports (Android 8.0).
        minSdk = 26
        // Android version the app is tested for.
        // PLAY: 35 -> 36 (Google Play requires 36 or higher).
        targetSdk = 36

        // Version shown to the user, and a counter that must go up.
        // (Every file uploaded to Google Play needs a higher versionCode
        // than the one before.)
        versionCode = 2
        versionName = "0.2.0"

        // CPU ONLY, arm64-v8a ONLY (your Realme P3).
        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        // PHASE 2: settings passed to CMake (the C++ build tool).
        externalNativeBuild {
            cmake {
                // Release is essential: a Debug build of llama.cpp is very slow.
                arguments += "-DCMAKE_BUILD_TYPE=Release"
                arguments += "-DANDROID_STL=c++_shared"

                // PLAY: build every C++ library for 16 KB memory pages
                // (Google Play rule). Needed with NDK 27; newer NDKs do it
                // by default.
                arguments += "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON"

                // llama.cpp: shared libraries, CPU only.
                arguments += "-DBUILD_SHARED_LIBS=ON"
                arguments += "-DLLAMA_BUILD_APP=OFF"
                arguments += "-DLLAMA_BUILD_COMMON=ON"
                arguments += "-DLLAMA_OPENSSL=OFF"

                // ggml: build several CPU variants and pick the best one
                // for the phone at run time.
                arguments += "-DGGML_NATIVE=OFF"
                arguments += "-DGGML_BACKEND_DL=ON"
                arguments += "-DGGML_CPU_ALL_VARIANTS=ON"
                arguments += "-DGGML_LLAMAFILE=OFF"
            }
        }
    }

    // PHASE 2: where our CMakeLists.txt is, and which CMake version to use
    // (the workflow installs the same version).
    externalNativeBuild {
        cmake {
            path("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    // PHASE 2: the CPU variant libraries are loaded from the app's native
    // library folder, so they must be extracted to disk on install.
    packaging {
        jniLibs {
            useLegacyPackaging = true
            pickFirsts += "**/libc++_shared.so"
        }
    }

    // PLAY: the signing recipe called "release". It is filled in ONLY when
    // all four environment variables exist (see the top of this file).
    signingConfigs {
        create("release") {
            if (havenCanSign) {
                storeFile = file(havenKeystorePath!!)
                storePassword = havenKeystorePassword
                keyAlias = havenKeyAlias
                keyPassword = havenKeyPassword
            }
        }
    }

    buildTypes {
        // The debug build (easy install, no signing key needed) is built
        // as before.
        release {
            // No code shrinking: our C++ code calls Kotlin by NAME (JNI),
            // and shrinking could rename those names and break the app.
            isMinifyEnabled = false

            // PLAY: sign the release build, but only when the key exists.
            if (havenCanSign) {
                signingConfig = signingConfigs.getByName("release")
            }

            // PLAY: put a small "symbol table" for the C++ libraries into
            // the release bundle. Google Play then shows readable names in
            // crash reports, and the "no debug symbols" warning goes away.
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
        }
    }

    // Java/Kotlin language level 17 (matches GitHub's build machine).
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Turn on Jetpack Compose (UI written as Kotlin code, no XML layouts).
    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Compose BOM = one version number that keeps all Compose
    // libraries compatible with each other.
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    // Core Android helpers
    implementation("androidx.core:core-ktx:1.15.0")
    // Splash screen library (needed by Theme.SplashScreen in themes.xml)
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    // Compose UI pieces
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")

    // Material 3 = the look of your designs (cards, buttons, sliders)
    implementation("androidx.compose.material3:material3")
    // Extra icons (menu, settings, send arrow, etc.)
    implementation("androidx.compose.material:material-icons-extended")

    // Screen-to-screen navigation (chat, settings)
    implementation("androidx.navigation:navigation-compose:2.8.5")
    // ViewModel = keeps screen data alive when the phone rotates
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    // ---------------- PHASE 3 (NEW) ----------------

    // ROOM = the database (SQLite) for chats and messages.
    //   room-runtime : the library itself.
    //   room-ktx     : lets the database work with Kotlin coroutines and
    //                  Flow (so the drawer list updates BY ITSELF when a
    //                  chat is added, renamed or deleted).
    //   room-compiler: the code writer. It runs at BUILD time through KSP
    //                  (that is why it says "ksp" and not "implementation").
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")

    // DATASTORE = saves the settings (threads, context, system prompt...)
    // on the phone, so they are still there after the app is closed.
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // LiteRT-LM = on-device .litertlm inference engine (CPU & GPU).
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.18.0")

    // ---------------- END PHASE 3 ----------------

    // Debug-only: lets Android Studio preview the UI. Not in the APK logic.
    debugImplementation("androidx.compose.ui:ui-tooling")
}