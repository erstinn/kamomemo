plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.erstinn.kamomemo"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "io.github.erstinn.kamomemo"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "1.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // ONNX Runtime takes 17 to 31 MB for each kind of processor, so there is one APK for each. Gradle installs
    // the right one. Phones have the first two, the emulator on a PC has the last.
    splits.abi {
        isEnable = true
        reset()
        include("arm64-v8a", "armeabi-v7a", "x86_64")
    }

    buildTypes {
        release {
            // Like the debug build, so that either can be installed over the other without losing anything.
            signingConfig = signingConfigs["debug"]
        }
    }
    testBuildType = providers.gradleProperty("testBuildType").getOrElse("debug")

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The dictionary is compressed already, and the networks hardly get any smaller.
    androidResources.noCompress += listOf("jmdict.bin", "onnx")

    packaging {
        resources {
            excludes += listOf("META-INF/versions/**", "META-INF/LICENSE*", "META-INF/*.md", "META-INF/DEPENDENCIES")
        }
    }

    // For OcrBenchmark. The tests are a package of their own, so the app does not grow.
    sourceSets["androidTest"].assets.directories.add(rootProject.file("benchmark").path)

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "2g"
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("kamomemo.screenshots", layout.buildDirectory.dir("screenshots").get().asFile.path)
                it.systemProperty("kamomemo.schemas", rootProject.file("shared/schemas/io.github.erstinn.kamomemo.data.KamoDatabase").path)
                it.testLogging { events("failed", "skipped") }
            }
        }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.coroutines.android)

    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.exifinterface)

    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.coroutines.test)
    // What the app used before, for comparison. See OcrBenchmark.
    androidTestImplementation(libs.mlkit.japanese)
}
