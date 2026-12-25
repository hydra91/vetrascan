plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.vetrascan.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.vetrascan.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "1.5.2"

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    val releaseKeystorePath = System.getenv("VETRASCAN_KEYSTORE_PATH")
    val releaseKeystorePassword = System.getenv("VETRASCAN_KEYSTORE_PASSWORD")
    val releaseKeyAlias = System.getenv("VETRASCAN_KEY_ALIAS")
    val releaseKeyPassword = System.getenv("VETRASCAN_KEY_PASSWORD")
    val hasReleaseSigning = !releaseKeystorePath.isNullOrBlank() &&
        !releaseKeystorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank() &&
        file(releaseKeystorePath).exists()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseKeystorePath!!)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        debug {
            manifestPlaceholders["admobAppId"] = "ca-app-pub-3940256099942544~3347511713"
        }
        release {
            manifestPlaceholders["admobAppId"] = "ca-app-pub-7241254960207086~7872633349"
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
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1,DEPENDENCIES,LICENSE,LICENSE.txt,NOTICE,NOTICE.txt}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    // Jetpack Compose BOM
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Efek kaca iOS (GPU Backdrop Blur lancar 60-165 FPS)
    implementation("dev.chrisbanes.haze:haze:1.1.1")

    // Simpan pengaturan tema, wallpaper, refresh rate, dan kunci biometrik lokal
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // Kunci Aplikasi Sidik Jari / Biometrik + PIN HP
    implementation("androidx.biometric:biometric:1.1.0")

    // CameraX Pro (Scan Kamera Resolusi Tertinggi Sensor HP)
    val cameraxVersion = "1.4.0"
    implementation("androidx.camera:camera-core:$cameraxVersion")
    implementation("androidx.camera:camera-camera2:$cameraxVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraxVersion")
    implementation("androidx.camera:camera-view:$cameraxVersion")

    // Google ML Kit Document Scanner (Auto-crop, Filter, Multi-page PDF)
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0-beta1")

    // Google ML Kit Text Recognition (OCR Offline)
    implementation("com.google.mlkit:text-recognition:16.0.1")

    // PDFBox Android (Merge, Split, Compress, E-Sign, Watermark, Password Lock)
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    // Google AdMob (Iklan Banner Adaptif — Otomatis Test ID di Debug & ID Asli di Release)
    implementation("com.google.android.gms:play-services-ads:23.6.0")

    // Guava Android (Fix konflik ListenableFuture antara CameraX & Google AdMob)
    implementation("com.google.guava:guava:32.1.3-android")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
