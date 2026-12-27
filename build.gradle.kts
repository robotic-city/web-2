import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
}

// Poslední řada s podporou Androidu 5-7. Nezvyšovat.
val geckoViewVersion = "143.0.20251003115653"

// Volitelný vlastní podpis pro release, viz keystore.properties.example.
val keystoreFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystoreFile.exists()) keystoreFile.inputStream().use { load(it) }
}

android {
    namespace = "com.example.geckobrowser"
    compileSdk = 35 // GeckoView 143 přináší androidx.core 1.16.0, které s compileSdk 34 neprojde

    defaultConfig {
        applicationId = "com.example.geckobrowser"
        minSdk = 23
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    // GeckoView vychází jako samostatná knihovna pro každý procesor, proto flavors místo splits.
    flavorDimensions += "abi"
    productFlavors {
        create("arm32") {
            dimension = "abi"
            ndk { abiFilters += "armeabi-v7a" }
        }
        create("arm64") {
            dimension = "abi"
            ndk { abiFilters += "arm64-v8a" }
        }
    }

    signingConfigs {
        if (keystoreFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Bez keystore.properties se použije ladicí klíč, aby šlo APK rovnou nainstalovat.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        // GeckoView používá i API novější než Android 6 (např. Collection.stream).
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    packaging {
        // Stejně jako Firefox: knihovny se při instalaci rozbalí a APK je menší.
        jniLibs { useLegacyPackaging = true }
    }

    androidResources {
        // omni.ja (vnitřní soubory Gecka) musí zůstat v APK nekomprimovaný.
        noCompress += "ja"
    }

    lint {
        // Jinak by release build mohl skončit chybou kvůli targetSdk 34 (pravidlo Google Play).
        checkReleaseBuilds = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    "arm32Implementation"("org.mozilla.geckoview:geckoview-armeabi-v7a:$geckoViewVersion")
    "arm64Implementation"("org.mozilla.geckoview:geckoview-arm64-v8a:$geckoViewVersion")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
}
