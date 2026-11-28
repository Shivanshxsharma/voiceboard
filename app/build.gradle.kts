import com.android.build.api.variant.ApplicationVariant
import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    kotlin("plugin.serialization") version "2.4.0"
    kotlin("plugin.compose") version "2.4.0"
}

// VoiceBoard: on-device speech-to-text library, fetched and checksummed by the fetchSherpaOnnx task below
val sherpaOnnxVersion = "2.0.3"
val sherpaOnnxSha256 = "7744a3a8f08f017d59c2d8ed8d9b700345561f5abe9f4e06dc6eaef3a0b977b4"
val sherpaOnnxAar: File get() = file("libs/sherpa-onnx-static-link-onnxruntime-$sherpaOnnxVersion.aar")

android {
    compileSdk = 37

    defaultConfig {
        applicationId = "com.shivansh.voiceboard" // VoiceBoard (was helium314.keyboard)
        minSdk = 24 // VoiceBoard: Tink, OkHttp and DataStore need 23+ (HeliBoard: 21)
        targetSdk = 37
        versionCode = 3 // VoiceBoard's own release counter
        versionName = "1.0.0"
        // HeliBoard version this fork is based on. AppUpgrade compares stored version codes against
        // HeliBoard's numbering, so it uses this instead of versionCode. Update it when merging upstream.
        buildConfigField("int", "HELIBOARD_VERSION_CODE", "4201")
        buildConfigField("String", "HELIBOARD_VERSION_NAME", "\"4.2\"")
        ndk {
            abiFilters.clear()
            // VoiceBoard: `-Pvoiceboard.abi=arm64-v8a` builds for one ABI only (on-device speech adds ~10-28 MB per ABI)
            val onlyAbis = (project.findProperty("voiceboard.abi") as String?)?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
            abiFilters.addAll(onlyAbis ?: listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64"))
        }
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro", "voiceboard-rules.pro")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            isDebuggable = false
            isJniDebuggable = false
            // VoiceBoard: sideload builds for sharing are signed with this machine's debug key (no release keystore).
            // Keep building releases on this machine so updates install over earlier ones.
            signingConfig = signingConfigs.getByName("debug")
        }
        create("nouserlib") { // same as release, but does not allow the user to provide a library
            isMinifyEnabled = true
            isShrinkResources = false
            isDebuggable = false
            isJniDebuggable = false
        }
        debug {
            // "normal" debug has minify for smaller APK to fit the GitHub 25 MB limit when zipped
            // and for better performance in case users want to install a debug APK
            isMinifyEnabled = true
            isJniDebuggable = false
            applicationIdSuffix = ".debug"
        }
        create("runTests") { // build variant for running tests on CI that skips tests known to fail
            isMinifyEnabled = false
            isJniDebuggable = false
        }
        create("debugNoMinify") { // for faster builds in IDE
            isDebuggable = true
            isMinifyEnabled = false
            isJniDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".debug"
            isDefault = true
        }

        androidComponents.onVariants { variant: ApplicationVariant ->
            if (variant.buildType == "debug") {
                // got a little too big for GitHub after some dependency upgrades, so we remove the largest dictionary
                variant.androidResources.ignoreAssetsPatterns = listOf("main_ro.dict")
                variant.proguardFiles = emptyList()
                //noinspection ProguardAndroidTxtUsage we intentionally use the "normal" file here
                variant.proguardFiles.add(project.layout.buildDirectory.file(project.buildFile.parent + "/dontoptimize.pro"))
                variant.proguardFiles.add(project.layout.buildDirectory.file(project.buildFile.parent + "/proguard-rules.pro"))
                variant.proguardFiles.add(project.layout.buildDirectory.file(project.buildFile.parent + "/voiceboard-rules.pro")) // VoiceBoard
            }
            // VoiceBoard: content provider authorities follow the application ID, so the standard,
            // offline and debug builds (and stock HeliBoard) can all be installed side by side
            for ((name, suffix) in listOf("clipboard_provider_authority" to ".clipprovider", "gesture_data_provider_authority" to ".provider")) {
                variant.resValues.put(
                    variant.makeResValueKey("string", name),
                    variant.applicationId.map { com.android.build.api.variant.ResValue(it + suffix) }
                )
            }
            variant.outputs.forEach { output ->
                if (output is com.android.build.api.variant.impl.VariantOutputImpl) {
                    output.outputFileName = "VoiceBoard_${defaultConfig.versionName}-${variant.flavorName}-${variant.buildType}.apk"
                }
            }
        }
    }

    // VoiceBoard flavors. "standard" may use the network (only for user-started voice
    // dictation, key tests and GIF search). "offline" has no INTERNET permission at all.
    flavorDimensions += "network"
    productFlavors {
        create("standard") {
            dimension = "network"
            buildConfigField("boolean", "NETWORK_ENABLED", "true")
        }
        create("offline") {
            dimension = "network"
            applicationIdSuffix = ".offline"
            versionNameSuffix = "-offline"
            buildConfigField("boolean", "NETWORK_ENABLED", "false")
        }
    }

    sourceSets {
        // branding overlay shared by all flavors (flavor resources override main resources)
        getByName("standard").res.directories.add("src/voiceboard/res")
        getByName("offline").res.directories.add("src/voiceboard/res")
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        compose = true
        resValues = true // VoiceBoard: provider authorities are generated from the app ID
    }

    externalNativeBuild {
        ndkBuild {
            path = File("src/main/jni/Android.mk")
        }
    }
    ndkVersion = "28.0.13004108"

    packaging {
        jniLibs {
            // shrinks APK by 3 MB, zipped size unchanged
            useLegacyPackaging = true
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // see https://github.com/HeliBorg/HeliBoard/issues/477
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    namespace = "helium314.keyboard.latin"
    lint {
        abortOnError = true
    }
}

dependencies {
    // androidx
    implementation("androidx.core:core-ktx:1.17.0") // 1.18.0 requires minSdk 23
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.autofill:autofill:1.3.0")
    implementation("androidx.viewpager2:viewpager2:1.1.0")

    // kotlin
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")

    // compose
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2025.11.01")) // newer requires minSdk 23
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    "debugNoMinifyImplementation"("androidx.compose.ui:ui-tooling")
    implementation("androidx.navigation:navigation-compose:2.9.8")
    implementation("sh.calvin.reorderable:reorderable:3.1.0") // for easier re-ordering
    implementation("com.github.skydoves:colorpicker-compose:1.1.3") // for user-defined colors, newer requires minSdk 23

    // test
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit")
    testImplementation("org.mockito:mockito-core:5.23.0")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.test:runner:1.7.0")
    testImplementation("androidx.test:core:1.7.0")

    // VoiceBoard: encrypted API key storage (Android Keystore-backed Tink keyset + DataStore)
    implementation("com.google.crypto.tink:tink-android:1.24.0")
    implementation("androidx.datastore:datastore-preferences:1.3.0")
    // VoiceBoard: HTTP for AI providers, only in the flavor that is allowed to use the network
    "standardImplementation"("com.squareup.okhttp3:okhttp:5.5.1")
    "testStandardImplementation"("com.squareup.okhttp3:mockwebserver3:5.5.1")
    // VoiceBoard: GIF tab images (standard flavor only, like all network code)
    "standardImplementation"("io.coil-kt.coil3:coil:3.6.3")
    "standardImplementation"("io.coil-kt.coil3:coil-gif:3.6.3")
    "standardImplementation"("io.coil-kt.coil3:coil-network-okhttp:3.6.3")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    // VoiceBoard: on-device speech-to-text (sherpa-onnx, Apache-2.0; ONNX Runtime statically linked, MIT).
    // Not on Maven: fetched from the official GitHub release and checked against its SHA-256 (see below).
    implementation(files(sherpaOnnxAar))
}

// ---- VoiceBoard: fetch the sherpa-onnx Android library (kept out of git: 40 MB) ----

val fetchSherpaOnnx = tasks.register("fetchSherpaOnnx") {
    val target = sherpaOnnxAar
    val expected = sherpaOnnxSha256
    val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaOnnxVersion/${target.name}"
    outputs.file(target)
    doLast {
        fun sha256(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { input ->
                val buffer = ByteArray(1 shl 16)
                while (true) { val n = input.read(buffer); if (n < 0) break; md.update(buffer, 0, n) }
            }
            return md.digest().joinToString("") { b -> "%02x".format(b) }
        }
        if (target.exists() && sha256(target) == expected) return@doLast
        target.parentFile.mkdirs()
        val tmp = File(target.parentFile, target.name + ".part")
        logger.lifecycle("Downloading $url")
        URI(url).toURL().openStream().use { input -> tmp.outputStream().use { output -> input.copyTo(output) } }
        val actual = sha256(tmp)
        if (actual != expected) {
            tmp.delete()
            throw GradleException("sherpa-onnx checksum mismatch: expected $expected, got $actual")
        }
        if (!tmp.renameTo(target)) throw GradleException("could not move ${tmp.name} into place")
    }
}
tasks.named("preBuild") { dependsOn(fetchSherpaOnnx) }
