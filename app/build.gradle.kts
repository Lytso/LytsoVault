plugins {
    id("com.android.application")
}

android {
    namespace = "com.lytso.vault"
    compileSdk = 36
    ndkVersion = "25.2.9519653"

    defaultConfig {
        applicationId = "com.lytso.vault"
        minSdk = 23
        targetSdk = 36
        versionCode = 20100
        versionName = "2.1.0"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }

        externalNativeBuild {
            cmake {
                cFlags += listOf(
                    "-std=c89",
                    "-Os",
                    "-flto",
                    "-ffunction-sections",
                    "-fdata-sections",
                    "-fvisibility=hidden",
                    "-pthread",
                    "-DNDEBUG"
                )
            }
        }

        androidResources {
            localeFilters += listOf("en", "pt-rBR")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/jni/argon2/CMakeLists.txt")
        }
    }

    signingConfigs {
        val ksPath = System.getenv("LYTSO_KEYSTORE_PATH")
        if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = System.getenv("LYTSO_KEYSTORE_PASS") ?: ""
                keyAlias = System.getenv("LYTSO_KEY_ALIAS") ?: ""
                keyPassword = System.getenv("LYTSO_KEY_PASS") ?: ""
            }
        }
    }

    buildTypes {
        getByName("debug") {
            isMinifyEnabled = false
            isShrinkResources = false
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    flavorDimensions += "version"
    productFlavors {
        create("libre") {
            dimension = "version"
            applicationIdSuffix = ".libre"
        }
        create("free") {
            dimension = "version"
            applicationIdSuffix = ".free"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    packaging {
        resources {
            excludes += listOf(
                "META-INF/*.kotlin_module",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/DEPENDENCIES",
                "DebugProbesKt.bin"
            )
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        disable += listOf("MissingTranslation", "ExpiredTargetSdkVersion")
    }
}

// Zero runtime third-party dependencies! Pure Android SDK + minimal C Argon2id.
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
