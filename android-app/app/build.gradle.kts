import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
}

val keystoreProps = Properties().apply {
    val propFile = File(rootDir, "keystore.properties")
    if (propFile.exists()) {
        propFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.ailecemberi.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ailecemberi.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "5.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        create("release") {
            val ksPath = System.getenv("AC_KEYSTORE_PATH")
                ?: keystoreProps.getProperty("storeFile")
                ?: "release.jks"
            val ksFile = File(rootDir, ksPath)
            if (ksFile.exists()) {
                storeFile = ksFile
                storePassword = System.getenv("AC_STORE_PASS")
                    ?: keystoreProps.getProperty("storePassword")
                    ?: ""
                keyAlias = System.getenv("AC_KEY_ALIAS")
                    ?: keystoreProps.getProperty("keyAlias")
                    ?: "ailecemberi"
                keyPassword = System.getenv("AC_KEY_PASS")
                    ?: keystoreProps.getProperty("keyPassword")
                    ?: ""
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isDebuggable = false
            val relSigning = signingConfigs.getByName("release")
            if (relSigning.storeFile != null) {
                signingConfig = relSigning
            }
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

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

configurations.all {
    resolutionStrategy {
        force("com.google.errorprone:error_prone_annotations:2.18.0")
        force("javax.inject:javax.inject:1")
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Zero-internet Bluetooth + Wi-Fi Direct Mesh (Google Nearby Connections)
    implementation("com.google.android.gms:play-services-nearby:19.3.0")
    // High-accuracy satellite GPS location
    implementation("com.google.android.gms:play-services-location:21.3.0")
    // Zero-camera-permission QR Code scanner (Google Play Services Code Scanner)
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    // Native Android Google Sign-In Account Picker + Firebase Auth
    implementation("com.google.android.gms:play-services-auth:21.2.0")
    implementation("com.google.firebase:firebase-auth:21.1.0")
    implementation("com.google.firebase:firebase-common:20.2.0")
    implementation("androidx.browser:browser:1.8.0")

    testImplementation("junit:junit:4.13.2")
}
