import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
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
        namespace = "dev.zophop.core.model"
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
            api(libs.kotlinx.serialization.json)
        }

        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }

        val jvmAndroidMain = create("jvmAndroidMain") {
            dependsOn(commonMain.get())
        }

        androidMain {
            dependsOn(jvmAndroidMain)
        }

        jvmMain {
            dependsOn(jvmAndroidMain)
        }
    }
}

publishing {
    publications.withType<MavenPublication>().configureEach {
        pom {
            name.set("ZopHop Core Model")
            description.set("Core workflow, trigger, action, and plugin domain models for ZopHop.")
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

tasks.register("assembleRelease") {
    dependsOn("bundleAndroidMainAar")
}

tasks.register("publishReleasePublicationToMavenLocal") {
    dependsOn("publishToMavenLocal")
}
