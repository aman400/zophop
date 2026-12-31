import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.parcelize)
    alias(libs.plugins.kotlin.serialization)
    `maven-publish`
}

val isJitPack =
    providers.environmentVariable("JITPACK").orNull == "true" ||
        providers.gradleProperty("jitpack").orNull == "true"
val defaultAppVersion = providers.gradleProperty("ZOPHOP_VERSION").orElse("1.0.0")

val sdkVersion =
    if (isJitPack) {
        providers.gradleProperty("version")
            .orElse(providers.environmentVariable("VERSION"))
            .orElse(defaultAppVersion)
            .get()
    } else {
        providers.gradleProperty("publishVersion")
            .orElse(providers.environmentVariable("PUBLISH_VERSION"))
            .orElse(defaultAppVersion)
            .get()
            .removePrefix("v")
    }

val sdkGroup =
    if (isJitPack) {
        providers.gradleProperty("publishGroup")
            .orElse("com.github.aman400.zophop")
            .get()
    } else {
        "dev.zophop"
    }

group = sdkGroup
version = sdkVersion

kotlin {
    applyDefaultHierarchyTemplate()

    android {
        namespace = "dev.zophop.plugin.api.kmp"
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
            freeCompilerArgs.addAll(
                "-P",
                "plugin:org.jetbrains.kotlin.parcelize:additionalAnnotation=dev.zophop.plugin.api.CommonParcelize",
            )
        }
    }

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            freeCompilerArgs.addAll(
                "-P",
                "plugin:org.jetbrains.kotlin.parcelize:additionalAnnotation=dev.zophop.plugin.api.CommonParcelize",
            )
        }
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            api(libs.kotlinx.coroutines.core)
        }

        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }

        val jvmAndroidMain = create("jvmAndroidMain") {
            dependsOn(commonMain.get())
            dependencies {
                implementation(libs.okhttp)
            }
        }

        androidMain {
            dependsOn(jvmAndroidMain)
        }

        jvmMain {
            dependsOn(jvmAndroidMain)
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

publishing {
    publications.withType<MavenPublication>().configureEach {
        pom {
            name.set("ZopHop Plugin API KMP")
            description.set("Multiplatform contracts and security validators for ZopHop workflow plugins.")
            url.set("https://github.com/aman400/zophop")
            licenses {
                license {
                    name.set("MIT License")
                    url.set("https://opensource.org/licenses/MIT")
                }
            }
        }
    }

    repositories {
        maven {
            name = "GitHubPackages"
            val repo =
                providers.environmentVariable("GITHUB_REPOSITORY")
                    .orElse("aman400/zophop")
                    .get()
            url = uri("https://maven.pkg.github.com/$repo")
            credentials {
                username =
                    providers.environmentVariable("GITHUB_ACTOR")
                        .orElse(providers.gradleProperty("gpr.user"))
                        .orNull
                password =
                    providers.environmentVariable("GITHUB_TOKEN")
                        .orElse(providers.gradleProperty("gpr.key"))
                        .orNull
            }
        }
    }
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
