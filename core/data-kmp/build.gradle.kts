import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

kotlin {
    applyDefaultHierarchyTemplate()

    android {
        namespace = "dev.zophop.core.data.kmp"
        compileSdk {
            version =
                release(37) {
                    minorApiLevel = 2
                }
        }
        minSdk = 26

        withHostTest {}

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            api(libs.androidx.room.runtime)
            implementation(libs.androidx.sqlite.bundled)
            implementation(libs.kotlinx.serialization.json)
        }

        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }

        val jvmAndroidMain = create("jvmAndroidMain") {
            dependsOn(commonMain.get())
        }

        androidMain {
            dependsOn(jvmAndroidMain)
            dependencies {
                implementation(libs.androidx.core.ktx)
                implementation(libs.sqlcipher.android)
            }
        }

        jvmMain {
            dependsOn(jvmAndroidMain)
        }

        iosMain.dependencies {
            implementation(libs.cryptography.core)
            implementation(libs.cryptography.provider.apple)
        }

        getByName("jvmTest") {
            kotlin.srcDir("src/jvmAndroidTest/kotlin")
            dependencies {
                implementation(libs.junit)
            }
        }

        getByName("androidHostTest") {
            kotlin.srcDir("src/jvmAndroidTest/kotlin")
            dependencies {
                implementation(libs.junit)
            }
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    add("kspAndroid", libs.androidx.room.compiler)
    add("kspJvm", libs.androidx.room.compiler)
    add("kspIosArm64", libs.androidx.room.compiler)
    add("kspIosSimulatorArm64", libs.androidx.room.compiler)
}

afterEvaluate {
    val testProvider =
        if ("test" in tasks.names) {
            tasks.named("test")
        } else {
            tasks.register("test")
        }
    testProvider.configure {
        dependsOn("jvmTest", "testAndroidHostTest")
    }
}
