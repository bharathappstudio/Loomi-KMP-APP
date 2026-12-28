plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.services)
}

// Dummy task to satisfy IDE sync requirement for Gradle 9.x/Kotlin 2.x
tasks.register("prepareKotlinBuildScriptModel") {}

android {
    namespace = "com.echo.loomi"
    compileSdk = 36
    val supabasePublishableKey = providers.gradleProperty("supabasePublishableKey")
        .orElse(providers.environmentVariable("LOOMI_SUPABASE_PUBLISHABLE_KEY"))
        .getOrElse("sb_publishable_hrIimqvzkkjCAkxF7yE_sA_GU14UvHT")

    androidResources {
        localeFilters += "en"
    }

    defaultConfig {
        applicationId = "com.echo.loomi"
        minSdk = 24
        targetSdk = 36
        buildConfigField("String", "SUPABASE_URL", "\"https://caxrggxymptrpujvtszr.supabase.co\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"$supabasePublishableKey\"")
        versionCode = providers.environmentVariable("APP_VERSION_CODE").orElse("3").get().toInt()
        versionName = providers.environmentVariable("APP_VERSION_NAME").orElse("2.0").get()

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Removed x86/x86_64 to save ~25MB. APK will only work on real ARM devices.
        ndk {
            abiFilters.addAll(listOf("armeabi-v7a", "arm64-v8a"))
        }
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("LOOMI_KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank()) {
                storeFile = file(keystorePath)
            }
            storePassword = System.getenv("LOOMI_STORE_PASSWORD")
            keyAlias = System.getenv("LOOMI_KEY_ALIAS")
            keyPassword = System.getenv("LOOMI_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )

            // Further optimization
            ndk {
                debugSymbolLevel = "none"
            }
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/*.kotlin_module"
            excludes += "/*.txt"
            excludes += "/com/google/thirdparty/publicsuffix/PublicSuffixPatterns.dat"
            excludes += "google/protobuf/*.proto"
            excludes += "google/protobuf/**/*.proto"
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
}

dependencies {
    implementation(libs.androidx.material3)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui.text.google.fonts)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation("androidx.compose.foundation:foundation")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.coil.compose)
    implementation(libs.coil.svg)
    implementation(libs.material)
    implementation(libs.play.services.auth)
    implementation(libs.androidx.credentials.auth)
    implementation(libs.androidx.credentials.play.auth)
    implementation(libs.googleid.auth)
    implementation(libs.google.generativeai)
    implementation(libs.play.services.location)
    implementation(libs.play.services.wallet)
    implementation(libs.play.services.pay)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.database)
    implementation(libs.firebase.messaging)
    implementation("com.google.firebase:firebase-functions")
    implementation(libs.firebase.storage)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation("androidx.media:media:1.7.0")
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.video)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.camera.extensions)
    implementation(libs.livekit.android)
    implementation(libs.billing.ktx)
    implementation(libs.zxing.core)

    // Media3 ExoPlayer (Native player for Coverr 30s previews in Shorts.kt)
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
