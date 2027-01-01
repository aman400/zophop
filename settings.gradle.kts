pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "ZopHop"
include(":app")
include(":core:model")
include(":core:plugin-api-kmp")
include(":core:plugin-api")
include(":core:data-kmp")
include(":core:data")
include(":core:engine-kmp")
include(":core:engine")
include(":core:ui-kmp")
include(":core:ui")
include(":core:webrtc")
include(":feature:workflows")
include(":feature:preconditions")
include(":feature:backup")
include(":feature:credentials")
include(":feature:location")
include(":feature:chat:domain-kmp")
include(":feature:chat:domain")
include(":feature:chat:media")
include(":feature:chat:ui")
include(":feature:chat:transfer-kmp")
include(":feature:chat:transfer")
include(":feature:calls:domain-kmp")
include(":feature:calls:domain")
include(":feature:calls:engine")
include(":feature:calls:ui")
include(":plugins:call")
include(":plugins:sms")
include(":plugins:gps")
include(":plugins:ntfy-kmp")
include(":plugins:ntfy")
include(":plugins:gotify-kmp")
include(":plugins:gotify")
include(":plugins:immich-kmp")
include(":plugins:appointments-kmp")
include(":plugins:periods-kmp")
include(":plugins:notification")
include(":plugins:p2p-kmp")
include(":plugins:p2p")
include(":external:telegram-kmp")
include(":external:telegram")
include(":external:smtp-kmp")
include(":external:smtp")
include(":desktopApp")
include(":shared-ios")
