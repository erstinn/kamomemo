import java.util.zip.GZIPInputStream
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// Everything that needs no phone: text, dictionary, words and SSH. Android uses the JVM version.
kotlin {
    jvm {
        compilerOptions { jvmTarget = JvmTarget.JVM_17 }
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            implementation(libs.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        jvmMain.dependencies {
            implementation(libs.kuromoji.ipadic)
            implementation(libs.jsch)
            implementation(libs.bouncycastle)
            // Android has a package of its own with the same classes.
            compileOnly(libs.onnxruntime.jvm)
        }
        jvmTest.dependencies {
            implementation(libs.junit)
            implementation(libs.sqlite.jdbc)
            implementation(libs.onnxruntime.jvm)
            implementation(libs.coroutines.test)
        }
        iosMain.dependencies {
            implementation(libs.sqlite.bundled)
        }
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

// The dictionary the app ships is the dictionary the tests run against.
val packedDictionary = rootProject.layout.projectDirectory.file("app/src/main/assets/jmdict.bin")
val ocrModels = rootProject.layout.projectDirectory.dir("app/src/main/assets/ocr")

/** An iPhone app can read files where they are installed, so there the dictionary is not packed. */
abstract class IosData : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val ocr: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val dictionary: RegularFileProperty

    @get:Classpath
    abstract val kuromoji: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Inject
    abstract val archives: ArchiveOperations

    @get:Inject
    abstract val files: FileSystemOperations

    @TaskAction
    fun create() {
        files.sync {
            into(output)
            from(kuromoji.map(archives::zipTree)) {
                include("com/atilika/kuromoji/ipadic/*.bin")
                eachFile { path = name }
                includeEmptyDirs = false
            }
            from(ocr)
        }
        GZIPInputStream(dictionary.get().asFile.inputStream()).use { input ->
            output.file("jmdict.db").get().asFile.outputStream().use(input::copyTo)
        }
    }
}

val kuromojiFiles = configurations.create("kuromojiFiles") { isTransitive = false }
dependencies.add(kuromojiFiles.name, libs.kuromoji.ipadic)

val iosData = tasks.register<IosData>("iosData") {
    description = "Collects the dictionary, the tokenizer's tables and the networks for the iPhone app."
    dictionary = packedDictionary
    ocr = ocrModels
    kuromoji.from(kuromojiFiles)
    output = layout.buildDirectory.dir("ios-data")
}

tasks.named<Test>("jvmTest") {
    inputs.files(packedDictionary)
    inputs.dir(ocrModels)
    systemProperty("kamomemo.dictionary", packedDictionary.asFile.path)
    systemProperty("kamomemo.ocr", ocrModels.asFile.path)
    systemProperty("kamomemo.pcScript", rootProject.file("pc/kamomemo-clip").path)
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
    testLogging { events("failed", "skipped") }
}

// See OcrBenchmark.kt.
tasks.register<JavaExec>("ocrBenchmark") {
    description = "Reads the pictures of a benchmark set."
    val tests = kotlin.jvm().compilations.getByName("test")
    classpath = files(tests.output.allOutputs, tests.runtimeDependencyFiles)
    mainClass = "io.github.erstinn.kamomemo.core.ocr.OcrBenchmarkKt"
    systemProperty("kamomemo.dictionary", packedDictionary.asFile.path)
    systemProperty("kamomemo.ocr", ocrModels.asFile.path)
}

tasks.withType<KotlinNativeSimulatorTest>().configureEach {
    inputs.files(iosData)
    // simctl hands variables with this prefix to the program in the simulator.
    environment("SIMCTL_CHILD_KAMOMEMO_DATA", layout.buildDirectory.dir("ios-data").get().asFile.path)
}
