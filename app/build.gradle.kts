plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.services)
}

val envStoreFile = System.getenv("RELEASE_STORE_FILE")
val envStorePassword = System.getenv("RELEASE_STORE_PASSWORD")
val envKeyAlias = System.getenv("RELEASE_KEY_ALIAS")
val envKeyPassword = System.getenv("RELEASE_KEY_PASSWORD")

val propStoreFile = providers.gradleProperty("RELEASE_STORE_FILE").orNull
    ?: providers.gradleProperty("releaseStoreFile").orNull
val propStorePassword = providers.gradleProperty("RELEASE_STORE_PASSWORD").orNull
    ?: providers.gradleProperty("releaseStorePassword").orNull
val propKeyAlias = providers.gradleProperty("RELEASE_KEY_ALIAS").orNull
    ?: providers.gradleProperty("releaseKeyAlias").orNull
val propKeyPassword = providers.gradleProperty("RELEASE_KEY_PASSWORD").orNull
    ?: providers.gradleProperty("releaseKeyPassword").orNull

val targetStorePath = envStoreFile
    ?: propStoreFile
    ?: listOf(
        "release-key.p12",
        "filenest-2026",
        "keystore/filenest-2026",
        "D:/Uniquator/Android Branch/Filenest-Android/keystore/filenest-2026",
        "D:\\Uniquator\\Android Branch\\Filenest-Android\\keystore\\filenest-2026"
    ).firstOrNull { file(it).exists() }

val targetStorePassword = envStorePassword ?: propStorePassword
val targetKeyAlias = envKeyAlias ?: propKeyAlias ?: "key0"
val targetKeyPassword = envKeyPassword ?: propKeyPassword

val hasReleaseSigning = !targetStorePath.isNullOrEmpty() &&
    file(targetStorePath).exists() &&
    !targetStorePassword.isNullOrEmpty() &&
    !targetKeyAlias.isNullOrEmpty() &&
    !targetKeyPassword.isNullOrEmpty()

val hasStudioInjectedSigning =
    providers.gradleProperty("android.injected.signing.store.file").isPresent

val isCi = System.getenv("CI") == "true" || System.getenv("GITHUB_ACTIONS") == "true"

android {
    namespace = "me.uq.filenest"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "me.uq.filenest"
        minSdk = 26
        //noinspection OldTargetApi
        targetSdk = 36
        versionCode = providers.gradleProperty("versionCode").orNull?.toIntOrNull()
            ?: providers.gradleProperty("app_version_code").orNull?.toIntOrNull()
            ?: 4
        versionName = providers.gradleProperty("versionName").orNull
            ?: providers.gradleProperty("app_version").orNull
            ?: "1.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        multiDexEnabled = true
        ndk {
            abiFilters.add("arm64-v8a")
        }
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("release") {
            if (!targetStorePath.isNullOrEmpty()) {
                storeFile = file(targetStorePath)
            }
            if (!targetStorePassword.isNullOrEmpty()) {
                storePassword = targetStorePassword
            }
            keyAlias = targetKeyAlias
            if (!targetKeyPassword.isNullOrEmpty()) {
                keyPassword = targetKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

gradle.taskGraph.whenReady {
    val isReleaseRequested = allTasks.any { task ->
        val taskName = task.name.lowercase()
        taskName.contains("release") && (taskName.startsWith("assemble") || taskName.startsWith("bundle") || taskName.startsWith("package"))
    }
    if (isReleaseRequested) {
        val releaseSigning = android.signingConfigs.getByName("release")
        val missingParams = mutableListOf<String>()

        if (releaseSigning.storeFile == null || !releaseSigning.storeFile!!.exists()) {
            missingParams.add("RELEASE_STORE_FILE (keystore file missing or not found: ${releaseSigning.storeFile})")
        }
        if (releaseSigning.storePassword.isNullOrEmpty()) {
            missingParams.add("RELEASE_STORE_PASSWORD")
        }
        if (releaseSigning.keyAlias.isNullOrEmpty()) {
            missingParams.add("RELEASE_KEY_ALIAS")
        }
        if (releaseSigning.keyPassword.isNullOrEmpty()) {
            missingParams.add("RELEASE_KEY_PASSWORD")
        }

        if (missingParams.isNotEmpty() && !hasStudioInjectedSigning) {
            if (isCi) {
                throw GradleException(
                    "Release build task requested in CI, but release signing configuration is incomplete!\n" +
                    "Missing or invalid signing parameters:\n - " + missingParams.joinToString("\n - ") + "\n" +
                    "Failing release build to prevent generating an unsigned release artifact."
                )
            } else {
                logger.warn(
                    "Release signing parameters missing (${missingParams.joinToString(", ")}). " +
                    "Proceeding with an unsigned local release build."
                )
            }
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.icons.extended)
    implementation(libs.google.material)
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.okhttp)
    implementation(libs.glide)
    implementation(libs.glide.compose)
    implementation(libs.coil.compose)
    implementation(libs.pdfium.android)
    implementation(libs.itextg)
    implementation(libs.android.image.cropper)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.exifinterface)
    implementation(libs.zxing.core)
    implementation(libs.google.location)
    implementation(libs.play.services.mlkit.document.scanner)
    implementation(libs.google.auth)
    implementation(libs.play.services.ads)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.messaging)
    implementation(libs.coroutines.play.services)
    testImplementation(libs.junit)
    testImplementation("org.json:json:20231013")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
