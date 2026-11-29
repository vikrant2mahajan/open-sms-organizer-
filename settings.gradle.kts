val hasAndroidSdk = System.getenv("ANDROID_HOME") != null ||
    System.getenv("ANDROID_SDK_ROOT") != null ||
    file("local.properties").exists() ||
    providers.gradleProperty("includeAndroid").map { it.toBoolean() }.getOrElse(false)

pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
        if (System.getenv("ANDROID_HOME") != null ||
            System.getenv("ANDROID_SDK_ROOT") != null ||
            settingsDir.resolve("local.properties").exists() ||
            providers.gradleProperty("includeAndroid").map { it.toBoolean() }.getOrElse(false)
        ) {
            google()
        }
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        if (hasAndroidSdk) {
            google()
            maven { url = uri("https://jitpack.io") }
        }
    }
}

rootProject.name = "open-sms"

include(
    ":core:model",
    ":core:parser",
    ":core:classifier",
    ":core:search",
    ":core:backup",
)

if (hasAndroidSdk) {
    include(":app")
}
