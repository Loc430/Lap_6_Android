plugins {
    id("com.android.application")
}

val useLocalOpenCvModule = findProject(":opencv") != null

android {
    namespace = "com.lab06clone.facevision"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lab06clone.facevision"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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

    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core)
    implementation(libs.androidx.appcompat)
    implementation(libs.google.material)
    implementation(libs.androidx.constraintlayout)
    if (useLocalOpenCvModule) {
        // Recommended setup: import the official OpenCV Android SDK `sdk/java` module as `:opencv`.
        // This keeps OpenCVLoader, Utils, Mat, Imgproc, Core, and CascadeClassifier compatible.
        implementation(project(":opencv"))
    } else {
        // Fallback only when the local OpenCV Android SDK module is not configured on this machine.
        implementation(libs.opencv)
    }

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit.ext)
    androidTestImplementation(libs.androidx.espresso.core)
}
