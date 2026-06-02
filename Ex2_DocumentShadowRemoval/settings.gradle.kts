import java.util.Properties

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Ex2_DocumentShadowRemoval"
include(":app")

val localProperties = Properties()
val localPropertiesFile = rootDir.resolve("local.properties")
if (localPropertiesFile.isFile) {
    localPropertiesFile.inputStream().use(localProperties::load)
}

// Preferred OpenCV Android SDK integration for Android Studio:
// 1. Download the official OpenCV Android SDK.
// 2. Import the SDK module folder `<opencv-android-sdk>/sdk/java`, or point
//    `opencv.sdk.module=/absolute/path/to/opencv-android-sdk/sdk/java`
//    in local.properties.
// When that folder exists, we include it automatically as `:opencv`.
// If it is not configured, app/build.gradle.kts falls back to the Maven dependency.
val openCvSdkModulePath = localProperties.getProperty("opencv.sdk.module")?.trim().orEmpty()
if (openCvSdkModulePath.isNotEmpty()) {
    val openCvModuleDir = file(openCvSdkModulePath)
    if (openCvModuleDir.isDirectory) {
        include(":opencv")
        project(":opencv").projectDir = openCvModuleDir
    } else {
        println("OpenCV SDK module path not found: $openCvSdkModulePath. Falling back to Maven Central.")
    }
}
