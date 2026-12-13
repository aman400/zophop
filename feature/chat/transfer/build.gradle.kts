plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.zophop.feature.chat.transfer"
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 2
            }
    }

    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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
}

dependencies {
    implementation(project(":core:webrtc"))
    implementation(project(":core:data"))
    implementation(project(":core:model"))
    implementation(project(":plugins:p2p"))
    
    implementation(libs.androidx.core.ktx)
    
    testImplementation(libs.junit)
}
