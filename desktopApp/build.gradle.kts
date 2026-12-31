import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val osName = System.getProperty("os.name").lowercase()
val osArch = System.getProperty("os.arch").lowercase()
val webrtcNativeClassifier =
    when {
        osName.contains("mac") && (osArch.contains("aarch64") || osArch.contains("arm64")) -> "macos-aarch64"
        osName.contains("mac") -> "macos-x86_64"
        osName.contains("win") -> "windows-x86_64"
        osArch.contains("aarch64") || osArch.contains("arm64") -> "linux-aarch64"
        else -> "linux-x86_64"
    }
val jfxClassifier =
    when {
        osName.contains("mac") && (osArch.contains("aarch64") || osArch.contains("arm64")) -> "mac-aarch64"
        osName.contains("mac") -> "mac"
        osName.contains("win") -> "win"
        osArch.contains("aarch64") || osArch.contains("arm64") -> "linux-aarch64"
        else -> "linux"
    }

val desktopAppVersion =
    providers
        .gradleProperty("ZOPHOP_VERSION")
        .orElse("1.0.0")
        .get()
        .substringBefore('-')

val generateDesktopVersionResource by tasks.registering {
    val version = desktopAppVersion
    val outputDir = layout.buildDirectory.dir("generated/desktopResources")
    inputs.property("version", version)
    outputs.dir(outputDir)
    doLast {
        val dir = outputDir.get().asFile
        dir.mkdirs()
        dir.resolve("zophop-version.properties").writeText("version=$version\n")
    }
}

kotlin {
    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    sourceSets {
        val desktopMain by getting {
            resources.srcDir(generateDesktopVersionResource)
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(compose.material3)
                implementation(compose.materialIconsExtended)

                implementation(project(":core:model"))
                implementation(project(":core:plugin-api-kmp"))
                implementation(project(":core:data-kmp"))
                implementation(project(":core:engine-kmp"))
                implementation(project(":core:ui-kmp"))
                implementation(project(":plugins:p2p-kmp"))
                implementation(project(":plugins:ntfy-kmp"))
                implementation(project(":plugins:gotify-kmp"))
                implementation(project(":plugins:immich-kmp"))
                implementation(project(":plugins:appointments-kmp"))
                implementation(project(":plugins:periods-kmp"))
                implementation(project(":feature:chat:domain-kmp"))
                implementation(project(":feature:chat:transfer-kmp"))
                implementation(project(":feature:calls:domain-kmp"))

                implementation(libs.okhttp)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.kotlinx.coroutines.swing)
                implementation(libs.webrtc.java)
                implementation("dev.onvoid.webrtc:webrtc-java:${libs.versions.webrtcJava.get()}:$webrtcNativeClassifier")
                implementation(libs.jmdns)
                val jfxVersion = libs.versions.javafx.get()
                implementation("org.openjfx:javafx-base:$jfxVersion:$jfxClassifier")
                implementation("org.openjfx:javafx-graphics:$jfxVersion:$jfxClassifier")
                implementation("org.openjfx:javafx-controls:$jfxVersion:$jfxClassifier")
                implementation("org.openjfx:javafx-swing:$jfxVersion:$jfxClassifier")
                implementation("org.openjfx:javafx-media:$jfxVersion:$jfxClassifier")
            }
        }

        val desktopTest by getting {
            dependencies {
                implementation(libs.junit)
                implementation(libs.kotlinx.coroutines.test)
            }
        }
    }
}

compose.desktop {
    application {
        mainClass = "dev.zophop.desktop.MainKt"
        if (osName.contains("mac")) {
            jvmArgs +=
                listOf(
                    "-Dapple.awt.application.name=ZopHop",
                    "-Xdock:name=ZopHop",
                )
        }

        val appVersion = desktopAppVersion

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "ZopHop"
            packageVersion = appVersion
            description = "ZopHop Secure P2P Messaging, Calling & Workflows"
            modules(
                "java.sql",
                "java.naming",
                "java.management",
                "java.xml",
                "jdk.crypto.ec",
                "jdk.unsupported",
                "jdk.unsupported.desktop",
            )

            macOS {
                bundleID = "dev.zophop.desktop"
                iconFile.set(project.file("src/desktopMain/resources/zophop.icns"))
                entitlementsFile.set(project.file("src/desktopMain/resources/entitlements.plist"))
                runtimeEntitlementsFile.set(project.file("src/desktopMain/resources/runtime-entitlements.plist"))
                infoPlist {
                    extraKeysRawXml =
                        """
                        <key>NSCameraUsageDescription</key>
                        <string>ZopHop uses the camera for video calls.</string>
                        <key>NSMicrophoneUsageDescription</key>
                        <string>ZopHop uses the microphone for voice and video calls and voice notes.</string>
                        <key>NSLocalNetworkUsageDescription</key>
                        <string>ZopHop discovers paired devices on your local network.</string>
                        <key>NSBonjourServices</key>
                        <array>
                            <string>_zophop-p2p._tcp</string>
                        </array>
                        """.trimIndent()
                }
            }
            windows {
                menuGroup = "ZopHop"
                upgradeUuid = "8f4b2c1a-7e3d-4c92-a615-2d9f8b3e1a4c"
                dirChooser = true
                perUserInstall = true
                shortcut = true
                iconFile.set(project.file("src/desktopMain/resources/zophop.ico"))
            }
            linux {
                packageName = "zophop"
                iconFile.set(project.file("src/desktopMain/resources/zophop.png"))
                menuGroup = "ZopHop"
                appCategory = "Network"
                debMaintainer = "ZopHop <support@zophop.dev>"
            }
        }
    }
}
