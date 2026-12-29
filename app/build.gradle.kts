// SPDX-License-Identifier: GPL-3.0-or-later
import java.util.Properties
import javax.inject.Inject

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// LICENSES (SET → SYSTEM): the app carries the repository's own license texts, copied at build time
abstract class LicenseAssets : DefaultTask() {
    @get:InputFiles abstract val texts: ConfigurableFileCollection
    @get:OutputDirectory abstract val out: DirectoryProperty
    @get:Inject abstract val fs: FileSystemOperations

    @TaskAction fun copy() {
        fs.sync { from(texts); into(out.dir("licenses")) }
    }
}
val licenseAssets = tasks.register<LicenseAssets>("licenseAssets") {
    texts.from(rootProject.file("LICENSE"), rootProject.file("NOTICE"), rootProject.fileTree("third_party/licenses"))
}
androidComponents.onVariants { it.sources.assets?.addGeneratedSourceDirectory(licenseAssets, LicenseAssets::out) }

android {
    namespace = "com.thorbox.app"
    compileSdk = 36
    // The NDK the GitHub runner image already has (its default), so CI never downloads one: a failed download
    // there broke a main build. Local builds fetch it once if missing.
    ndkVersion = "27.3.13750724"

    defaultConfig {
        applicationId = "com.clamshellbeats.app"   // code packages stay com.thorbox.* (internal name)
        minSdk = 33
        targetSdk = 36
        // CI/release set these from git (minutes from 2026-01-01 to the commit = always-increasing versionCode, tag = name),
        // so every new build installs over the previous one.
        versionCode = (System.getenv("THORBOX_VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("THORBOX_VERSION_NAME") ?: "0.0.0-dev"
        // UPDATES: the commit this copy was built from (CI: the pull request's head, which build.txt names too)
        buildConfigField("String", "BUILD_SHA", "\"${System.getenv("THORBOX_BUILD_SHA") ?: ""}\"")
        ndk { abiFilters += ((findProperty("thorbox.abis") as String?)?.split(",") ?: listOf("arm64-v8a")) }
    }
    // Release signing comes from keystore.properties (git-ignored), or from environment variables in CI.
    // Without either, release builds are left unsigned rather than silently using the public debug key.
    val ksProps = Properties().apply {
        val f = rootProject.file("keystore.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    fun ks(key: String, env: String): String? = ksProps.getProperty(key) ?: System.getenv(env)
    val releaseStore = ks("storeFile", "THORBOX_KEYSTORE")
    signingConfigs {
        // A fixed, PUBLIC debug key checked into the repo (tools/dev-debug.keystore, password "android"),
        // so every CI debug build carries the same signature and installs over the last one without
        // wiping the app's data. It protects nothing: real releases are signed with the private key.
        getByName("debug") {
            val dev = rootProject.file("tools/dev-debug.keystore")
            if (dev.exists()) {
                storeFile = dev
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        if (releaseStore != null) create("release") {
            storeFile = file(releaseStore)
            storePassword = ks("storePassword", "THORBOX_KEYSTORE_PASSWORD")
            keyAlias = ks("keyAlias", "THORBOX_KEY_ALIAS")
            keyPassword = ks("keyPassword", "THORBOX_KEY_PASSWORD")
        }
    }

    buildTypes {
        // Debug builds use the release key when it's available (CI with secrets), so a debug APK
        // and a release APK can update each other. Otherwise: the local, per-machine debug key.
        debug {
            // No key → unsigned (can't be installed), unless CI explicitly allows a temporary debug signature.
            signingConfig = signingConfigs.findByName("release")
                ?: if (System.getenv("THORBOX_ALLOW_DEBUG_SIGNING") == "1") signingConfigs.getByName("debug") else null ?: signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // the private key when there is one; else (only if the release workflow allows it) the public dev key,
            // so a pre-release installs over dev builds
            signingConfig = signingConfigs.findByName("release")
                ?: if (System.getenv("THORBOX_ALLOW_DEBUG_SIGNING") == "1") signingConfigs.getByName("debug") else null
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
            buildConfigField("Boolean", "SELF_UPDATE", "true")
        }
        // PLAY: the Google Play build (./gradlew :app:bundlePlay → app-play.aab). Same as release, minus the
        // self-updater: Play doesn't allow an app to update itself outside Play, so src/play/AndroidManifest.xml
        // removes REQUEST_INSTALL_PACKAGES and the installer receiver, and SET → SYSTEM hides UPDATES.
        create("play") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            buildConfigField("Boolean", "SELF_UPDATE", "false")
        }
        debug { buildConfigField("Boolean", "SELF_UPDATE", "true") }
    }
    buildFeatures { compose = true; buildConfig = true }
    lint {
        textReport = true
        textOutput = file("stdout")          // print every finding in the CI log, not just the first
        abortOnError = true
        checkDependencies = true             // also lint :engine
    }
    packaging { jniLibs { useLegacyPackaging = false } }   // page-aligned, uncompressed .so (faster load)
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    sourceSets["main"].java.srcDirs("src/main/kotlin")
}

dependencies {
    implementation(project(":engine"))
    implementation(project(":core-model"))

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.savedstate:savedstate-ktx:1.2.1")
    implementation("androidx.documentfile:documentfile:1.1.0")
    // Installs the baseline profiles that Compose and AndroidX ship, so sideloaded builds start fast
    // and scroll without first-run jank (Play does this automatically; sideloads need this).
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // STEMS has no model to ship (HT-Demucs' trained weights aren't licensed for this), so its runtime isn't in the APK either.
    // The code still compiles against it: with a model that may ship, make this `implementation`, restore its -keep rule and its
    // NOTICE entry, and put the model in assets/models (stored uncompressed: androidResources { noCompress += "onnx" }).
    compileOnly("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")

    testImplementation(kotlin("test-junit"))
}
