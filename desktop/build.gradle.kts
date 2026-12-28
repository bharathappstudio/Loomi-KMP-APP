plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

val desktopGeneratedResourcesDir = layout.buildDirectory.dir("generated/desktop-resources")

val copyDesktopGoogleServices by tasks.registering(Copy::class) {
    from("../app/google-services.json")
    into(desktopGeneratedResourcesDir)
}

val generateDesktopSupabaseConfig by tasks.registering {
    val publishableKey = providers.gradleProperty("supabasePublishableKey")
        .orElse(providers.environmentVariable("LOOMI_SUPABASE_PUBLISHABLE_KEY"))
        .orElse("sb_publishable_hrIimqvzkkjCAkxF7yE_sA_GU14UvHT")
    val outputDirectory = desktopGeneratedResourcesDir
    val outputFile = outputDirectory.map { it.file("supabase-publishable-key.txt") }
    outputs.dir(outputDirectory)
    doLast {
        outputFile.get().asFile.apply {
            parentFile.mkdirs()
            writeText(publishableKey.orNull.orEmpty())
        }
    }
}

// Dummy task to satisfy IDE sync requirement for Gradle 9.x/Kotlin 2.x
tasks.register("prepareKotlinBuildScriptModel") {}

kotlin {
    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    
    // Add iOS Targets
    listOf(
        iosX64(),
        iosArm64(),
        iosSimulatorArm64()
    ).forEach {
        it.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
        }
    }
    
    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.ui)
                implementation(compose.components.resources)
                
                // Multiplatform Coroutines
                implementation(libs.kotlinx.coroutines.core)
            }
        }

        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
            }
        }
        
        val desktopMain by getting {
            dependsOn(commonMain)
            resources.srcDir(desktopGeneratedResourcesDir)
            dependencies {
                // Support for all Desktop platforms in one JAR
                implementation(compose.desktop.linux_x64)
                implementation(compose.desktop.windows_x64)
                implementation(compose.desktop.macos_x64)
                implementation(compose.desktop.macos_arm64)
                
                // Desktop specific dependencies (JVM only)
                implementation("com.squareup.okhttp3:okhttp:4.12.0")
                implementation("com.google.code.gson:gson:2.10.1")
                implementation(libs.kotlinx.coroutines.swing)
                
                // LiveKit Server SDK for token generation
                implementation(libs.livekit.server)
                
                // JavaFX for WebView support (Optimized for file size and current OS)
                val javafxVersion = "21.0.2"
                
                // Base JavaFX dependencies (API & bytecode)
                implementation("org.openjfx:javafx-base:$javafxVersion")
                implementation("org.openjfx:javafx-graphics:$javafxVersion")
                implementation("org.openjfx:javafx-controls:$javafxVersion")
                implementation("org.openjfx:javafx-web:$javafxVersion")
                implementation("org.openjfx:javafx-swing:$javafxVersion")
                implementation("org.openjfx:javafx-media:$javafxVersion")

                val osNameProp = System.getProperty("os.name").lowercase()
                val targetOsList = if (hasProperty("allPlatforms") || System.getenv("BUILD_ALL_PLATFORMS") == "true") {
                    listOf("win", "mac", "mac-aarch64", "linux")
                } else {
                    val current = when {
                        osNameProp.contains("win") -> "win"
                        osNameProp.contains("mac") -> if (System.getProperty("os.arch") == "aarch64") "mac-aarch64" else "mac"
                        else -> "linux"
                    }
                    listOf(current)
                }
                targetOsList.forEach { os ->
                    implementation("org.openjfx:javafx-base:$javafxVersion:$os")
                    implementation("org.openjfx:javafx-graphics:$javafxVersion:$os")
                    implementation("org.openjfx:javafx-controls:$javafxVersion:$os")
                    implementation("org.openjfx:javafx-web:$javafxVersion:$os")
                    implementation("org.openjfx:javafx-swing:$javafxVersion:$os")
                    implementation("org.openjfx:javafx-media:$javafxVersion:$os")
                }
            }
        }
        
        val iosX64Main by getting
        val iosArm64Main by getting
        val iosSimulatorArm64Main by getting
        val iosMain by creating {
            dependsOn(commonMain)
            iosX64Main.dependsOn(this)
            iosArm64Main.dependsOn(this)
            iosSimulatorArm64Main.dependsOn(this)
        }
    }
}

tasks.matching { it.name == "desktopProcessResources" }.configureEach {
    dependsOn(copyDesktopGoogleServices, generateDesktopSupabaseConfig)
}

compose.desktop {
    application {
        mainClass = "com.echo.loomi.desktop.MainKt"
        
        val osName = System.getProperty("os.name").lowercase()
        
        // Trust the environment's JAVA_HOME set by the build system/CI
        System.getenv("JAVA_HOME")?.let {
            javaHome = it
        }

        jvmArgs += listOf(
            "-Dcompose.application.dev.mode=false",
            "-Dcompose.interop.blending=true",
            "-Dcompose.swing.interop.expose.native.window=true",
            "-Dskiko.renderApi=SOFTWARE", 
            "--add-opens", "java.desktop/sun.awt=ALL-UNNAMED",
            "--add-opens", "java.desktop/java.awt.event=ALL-UNNAMED",
            "--add-opens", "java.desktop/sun.swing=ALL-UNNAMED",
            "--add-exports", "java.desktop/jdk.swing.interop=ALL-UNNAMED",
            "--add-exports", "jdk.unsupported.desktop/jdk.swing.interop=ALL-UNNAMED"
        )

        if (osName.contains("linux")) {
            jvmArgs += listOf(
                "-Djdk.gtk.version=3",
                "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED"
            )
        }
        nativeDistributions {
            // Include all required modules for networking, SSL, and WebView
            modules("java.desktop", "java.net.http", "jdk.httpserver", "jdk.crypto.ec", "jdk.unsupported", "java.sql", "java.xml", "java.naming", "java.management", "java.instrument", "jdk.jsobject", "java.scripting", "jdk.unsupported.desktop")

            // Windows (.exe, .msi), macOS (.dmg), Linux (.deb)
            targetFormats(
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Dmg, 
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Exe,
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Msi,
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Deb
            )
            packageName = "Loomi"
            packageVersion = "1.7.0"
            
            // macOS specific
            macOS {
                bundleID = "com.echo.loomi.desktop"
                iconFile.set(project.file("src/desktopMain/resources/icon.icns"))
            }
            
            // Windows specific
            windows {
                shortcut = true
                menu = true
                upgradeUuid = "ce32039a-6539-4d6d-8e42-0f9c31e9674a"
                iconFile.set(project.file("src/desktopMain/resources/icon.ico"))
            }

            // Linux specific
            linux {
                shortcut = true
                menuGroup = "Network;Chat"
                appCategory = "Network"
                iconFile.set(project.file("src/desktopMain/resources/icon.png"))
            }
        }
    }
}
