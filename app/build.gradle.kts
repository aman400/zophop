plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "dev.zophop"
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 2
            }
    }

    defaultConfig {
        applicationId = "dev.zophop"
        minSdk = 26
        targetSdk = 36
        versionCode = providers.gradleProperty("ZOPHOP_VERSION_CODE").map { it.toInt() }.orElse(1).get()
        versionName = providers.gradleProperty("ZOPHOP_VERSION").orElse("1.0.0").get()

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val keystoreFile = System.getenv("KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
            val storePasswordEnv = System.getenv("KEYSTORE_PASSWORD")
            val keyAliasEnv = System.getenv("KEY_ALIAS")
            val keyPasswordEnv = System.getenv("KEY_PASSWORD") ?: storePasswordEnv
            val storeFileObj =
                keystoreFile?.let { path ->
                    file(path).takeIf { it.exists() } ?: rootProject.file(path).takeIf { it.exists() }
                }
            if (storeFileObj != null &&
                !storePasswordEnv.isNullOrEmpty() &&
                !keyAliasEnv.isNullOrEmpty() &&
                !keyPasswordEnv.isNullOrEmpty()
            ) {
                storeFile = storeFileObj
                storePassword = storePasswordEnv
                keyAlias = keyAliasEnv
                keyPassword = keyPasswordEnv
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            manifestPlaceholders["appName"] = "ZopHop Debug"
        }
        release {
            manifestPlaceholders["appName"] = "ZopHop"
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            val releaseSigning = signingConfigs.getByName("release")
            if (releaseSigning.storeFile?.exists() == true) {
                signingConfig = releaseSigning
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = true
        }
    }

    packaging {
        resources {
            merges += "META-INF/services/dev.zophop.plugin.api.NodePluginModule"
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/INDEX.LIST",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            )
        }
    }
}

androidComponents {
    beforeVariants(selector().withBuildType("release")) { variant ->
        (variant as? com.android.build.api.variant.HasUnitTestBuilder)?.enableUnitTest = true
    }
    val abiVersionOffsets =
        mapOf(
            "armeabi-v7a" to 1,
            "arm64-v8a" to 2,
            "x86" to 3,
            "x86_64" to 4,
        )
    val baseVersionCode = android.defaultConfig.versionCode ?: 1
    val verName = android.defaultConfig.versionName ?: "1.0.0"
    onVariants { variant ->
        val suffix = if (variant.buildType == "debug") "-Debug" else ""
        variant.outputs.forEach { output ->
            val abi =
                output.filters
                    .find { it.filterType == com.android.build.api.variant.FilterConfiguration.FilterType.ABI }
                    ?.identifier
            val abiSegment = if (abi.isNullOrBlank()) "" else "-$abi"
            output.outputFileName.set("ZopHop$suffix$abiSegment-v$verName.apk")
            val offset = abiVersionOffsets[abi] ?: 0
            output.versionCode.set(baseVersionCode * 10 + offset)
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

tasks.whenTaskAdded {
    if (name.startsWith("lintVital")) {
        enabled = false
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:plugin-api"))
    implementation(project(":core:data"))
    implementation(project(":core:engine"))
    implementation(project(":core:ui"))
    implementation(project(":feature:workflows"))
    implementation(project(":feature:preconditions"))
    implementation(project(":feature:credentials"))
    implementation(project(":feature:backup"))
    implementation(project(":feature:location"))
    implementation(project(":feature:chat:domain"))
    implementation(project(":feature:chat:media"))
    implementation(project(":feature:chat:ui"))
    implementation(project(":feature:chat:transfer"))
    implementation(project(":feature:calls:domain"))
    implementation(project(":feature:calls:engine"))
    implementation(project(":feature:calls:ui"))

    implementation(project(":plugins:call"))
    implementation(project(":plugins:sms"))
    implementation(project(":plugins:gps"))
    implementation(project(":plugins:ntfy"))
    implementation(project(":plugins:gotify"))
    implementation(project(":plugins:immich-kmp"))
    implementation(project(":plugins:appointments-kmp"))
    implementation(project(":plugins:periods-kmp"))
    implementation(project(":plugins:notification"))
    implementation(project(":plugins:p2p"))
    implementation(project(":external:telegram-kmp"))
    implementation(project(":external:smtp-kmp"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.biometric)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.zxing.core)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.hilt.compiler)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
