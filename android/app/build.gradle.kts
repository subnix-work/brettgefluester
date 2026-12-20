import java.util.Properties

plugins {
    id("com.android.application")
}

// Release signing comes from android/keystore.properties (not in git):
//   storeFile=/path/to/release.jks
//   storePassword=...
//   keyAlias=...
//   keyPassword=...
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "de.subnix.brettgefluester"
    compileSdk = 37

    defaultConfig {
        applicationId = "de.subnix.brettgefluester"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        if (keystoreProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Debug builds only: ./gradlew assembleDebug -PbgBaseUrl=http://10.0.2.2:18080 points the app
            // at a local test instance (10.0.2.2 = host of the Android emulator).
            val override = (project.findProperty("bgBaseUrl") as String?) ?: "https://boardgame.subnix.de"
            buildConfigField("String", "BASE_URL", "\"$override\"")
        }
        release {
            buildConfigField("String", "BASE_URL", "\"https://boardgame.subnix.de\"")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.activity:activity-ktx:1.13.1")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("androidx.webkit:webkit:1.18.0")
    implementation("androidx.browser:browser:1.10.0")
    implementation("androidx.biometric:biometric:1.4.0")
    implementation("com.google.android.material:material:1.14.0")
}
