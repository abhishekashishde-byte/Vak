plugins {
    id("com.android.application")
}

val releaseKeystorePath = System.getenv("ANA_KEYSTORE_PATH")
val releaseKeystorePassword = System.getenv("ANA_KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("ANA_KEY_ALIAS")
val releaseKeyPassword = System.getenv("ANA_KEY_PASSWORD")
val releaseSigningReady = listOf(
    releaseKeystorePath,
    releaseKeystorePassword,
    releaseKeyAlias,
    releaseKeyPassword
).all { !it.isNullOrBlank() }

android {
    namespace = "com.ana.keyboard"
    compileSdk = 37
    ndkVersion = "28.2.13676358"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        applicationId = "com.ana.keyboard"
        minSdk = 28
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 33
        versionName = "0.22.3"
        ndk { abiFilters += (providers.gradleProperty("anaAbis").orNull
            ?: "arm64-v8a,armeabi-v7a,x86_64,x86").split(",") }
        externalNativeBuild { cmake { cppFlags += "-O2" } }
    }

    signingConfigs {
        if (releaseSigningReady) {
            create("release") {
                storeFile = file(releaseKeystorePath!!)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            if (releaseSigningReady) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}


dependencies {
    implementation("androidx.autofill:autofill:1.3.0")
    implementation("com.google.android.gms:play-services-auth-api-phone:18.3.1")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}


