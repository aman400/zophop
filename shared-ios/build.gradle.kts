plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    val iosTargets = listOf(iosArm64(), iosSimulatorArm64())
    iosTargets.forEach { target ->
        target.binaries.framework {
            baseName = "ZopHopShared"
            isStatic = true
            export(project(":core:model"))
            export(project(":core:plugin-api-kmp"))
            export(project(":core:data-kmp"))
            export(project(":core:engine-kmp"))
            export(project(":plugins:p2p-kmp"))
            export(project(":plugins:ntfy-kmp"))
            export(project(":plugins:gotify-kmp"))
            export(project(":external:telegram-kmp"))
            export(project(":external:smtp-kmp"))
            export(project(":feature:chat:domain-kmp"))
            export(project(":feature:chat:transfer-kmp"))
            export(project(":feature:calls:domain-kmp"))
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            api(project(":core:plugin-api-kmp"))
            api(project(":core:data-kmp"))
            api(project(":core:engine-kmp"))
            api(project(":plugins:p2p-kmp"))
            api(project(":plugins:ntfy-kmp"))
            api(project(":plugins:gotify-kmp"))
            api(project(":external:telegram-kmp"))
            api(project(":external:smtp-kmp"))
            api(project(":feature:chat:domain-kmp"))
            api(project(":feature:chat:transfer-kmp"))
            api(project(":feature:calls:domain-kmp"))
        }
    }
}
