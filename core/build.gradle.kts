import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Everything here is plain JVM code so it can be tested without a phone or emulator.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    implementation(libs.kuromoji.ipadic)
    implementation(libs.jsch)
    implementation(libs.bouncycastle)

    testImplementation(libs.junit)
    testImplementation(libs.sqlite.jdbc)
}

tasks.test {
    // The dictionary the app ships is the dictionary the tests run against.
    val dictionary = rootProject.file("app/src/main/assets/jmdict.bin")
    inputs.files(dictionary)
    systemProperty("kamomemo.dictionary", dictionary.path)
    systemProperty("kamomemo.pcScript", rootProject.file("pc/kamomemo-clip").path)
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
    testLogging { events("failed", "skipped") }
}
