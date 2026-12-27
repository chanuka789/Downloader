import com.android.build.api.variant.FilterConfiguration
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Release signing comes from environment variables set by the release workflow
// (from GitHub secrets). Nothing secret is stored in this repo.
val releaseKeystore: String? = System.getenv("FITCH_KEYSTORE_PATH")

// One APK per phone processor type keeps each APK small (Python, yt-dlp and ffmpeg are inside).
val abiCodes = mapOf("armeabi-v7a" to 1, "arm64-v8a" to 2) +
    // Only for the emulator tests on GitHub; never part of a release.
    if (System.getenv("FITCH_EMULATOR") != null) mapOf("x86_64" to 3) else emptyMap()

android {
    namespace = "com.chanuka.fitch"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.chanuka.fitch"
        // Android 10+: files are saved through MediaStore with no storage permission.
        minSdk = 29
        targetSdk = 35
        versionCode = (System.getenv("FITCH_VERSION_CODE") ?: "1").toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionName = System.getenv("FITCH_VERSION_NAME") ?: "1.0.0"
    }

    splits {
        abi {
            isEnable = true
            reset()
            include(*abiCodes.keys.toTypedArray())
            isUniversalApk = false
        }
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("FITCH_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("FITCH_KEY_ALIAS")
                keyPassword = System.getenv("FITCH_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // R8 makes Compose screens faster. The libraries that load parts of themselves by name are kept whole (proguard-rules.pro).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    packaging {
        // youtubedl-android needs its native files unpacked on the phone.
        jniLibs.useLegacyPackaging = true
        resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        // The build machine has no network for lint's checks of newer versions.
        checkReleaseBuilds = false
    }
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            val abi = output.filters.find { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier
            val code = abiCodes[abi] ?: 0
            output.versionCode.set((output.versionCode.get() ?: 1) * 10 + code)
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.work.runtime.ktx)
    implementation(libs.biometric)
    implementation(libs.youtubedl.library)
    implementation(libs.youtubedl.aria2c)
    implementation(libs.youtubedl.common)
    implementation(libs.androidx.webkit)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.json)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.core)
}

tasks.withType<Test>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        events("failed")
    }
}
