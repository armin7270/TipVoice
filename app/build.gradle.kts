plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "ir.tipstopnetwork.tipvoice"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "ir.tipstopnetwork.tipvoice"
        minSdk = 26
        targetSdk = 35
        val version = resolveAppVersion(
            tagName = System.getenv("GITHUB_REF_NAME"),
            fallbackName = providers.gradleProperty("tipvoice.versionName").get(),
            fallbackCode = providers.gradleProperty("tipvoice.versionCode").get().toInt(),
        )
        versionCode = version.code
        versionName = version.name

        // On-device engine: tinyasr (native/tinyasr, Rust) behind a small JNI layer (native/jni).
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    // Builds libtipvoice_asr.so with CMake, which runs cargo for each ABI. Needs Rust and its Android targets
    // (see native/README.md). -Ptipvoice.skipNative=true builds without it; the on-device engine then reports
    // itself unavailable and own-server profiles still work.
    if (providers.gradleProperty("tipvoice.skipNative").orNull != "true") {
        externalNativeBuild {
            cmake {
                path = file("../native/jni/CMakeLists.txt")
                version = "3.22.1"
            }
        }
    }

    // Release signing: only configured when the keystore env vars are present
    // (CI secrets). Without them (forks, local builds) the build still works:
    // debug uses the default debug key and release stays unsigned.
    val keystorePath = System.getenv("TIPVOICE_KEYSTORE_FILE")
    val hasSigning = !keystorePath.isNullOrBlank() && file(keystorePath).exists()
    if (hasSigning) {
        signingConfigs {
            create("tipvoice") {
                storeFile = file(keystorePath!!)
                if (keystorePath.endsWith(".p12") || keystorePath.endsWith(".pfx")) storeType = "PKCS12"
                storePassword = System.getenv("TIPVOICE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("TIPVOICE_KEY_ALIAS")
                keyPassword = System.getenv("TIPVOICE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            // A stable key lets CI builds update in place over each other.
            if (hasSigning) signingConfig = signingConfigs.getByName("tipvoice")
        }
        release {
            if (hasSigning) signingConfig = signingConfigs.getByName("tipvoice")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // Required for reproducible builds and by F-Droid: no Google-signed dependency blob in the APK.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
            isIncludeAndroidResources = true
            all { test ->
                test.dependsOn(syncRobolectricJars)
                test.systemProperty("robolectric.offline", "true")
                test.systemProperty("robolectric.dependency.dir", layout.buildDirectory.dir("robolectric-deps").get().asFile.path)
                // Optional: real tinyasr JNI smoke test on the host (see native/host-smoke.sh).
                System.getProperty("tipvoice.asr.hostLibDir")?.let {
                    test.systemProperty("java.library.path", it)
                    test.systemProperty("tipvoice.asr.models", System.getProperty("tipvoice.asr.models") ?: "")
                    test.systemProperty("tipvoice.asr.wav", System.getProperty("tipvoice.asr.wav") ?: "")
                }
                // Optional: render screenshots of the real screens (see docs/DESIGN.md).
                System.getProperty("tipvoice.screenshots.dir")?.let {
                    test.systemProperty("tipvoice.screenshots.dir", it)
                    test.systemProperty("roborazzi.test.record", "true")
                }
            }
        }
    }
}

// Robolectric's Android runtime jar is resolved by Gradle (cached, works offline) instead of being
// fetched by the test runner at run time, which is flaky on CI.
// One configuration per SDK jar, because Gradle would otherwise keep only the newest version.
val robolectricSdk34 by configurations.creating
val robolectricSdk35 by configurations.creating
val syncRobolectricJars by tasks.registering(Sync::class) {
    from(robolectricSdk34)
    from(robolectricSdk35)
    into(layout.buildDirectory.dir("robolectric-deps"))
}

dependencies {
    robolectricSdk34("org.robolectric:android-all-instrumented:14-robolectric-10818077-i7")
    robolectricSdk35("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.security.crypto)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.androidx.ui.test.junit4)
}

// Keep in sync with ir.tipstopnetwork.tipvoice.version.AppVersion (same tag grammar and versionCode scheme).
private data class ResolvedAppVersion(val name: String, val code: Int)

private fun resolveAppVersion(tagName: String?, fallbackName: String, fallbackCode: Int): ResolvedAppVersion {
    val match = Regex("""^v(\d+)\.(\d+)\.(\d+)$""").matchEntire(tagName ?: "")
    if (match != null) {
        val (major, minor, patch) = match.destructured
        val code = major.toInt() * 10_000 + minor.toInt() * 100 + patch.toInt()
        return ResolvedAppVersion("$major.$minor.$patch", code)
    }
    return ResolvedAppVersion(fallbackName, fallbackCode)
}
