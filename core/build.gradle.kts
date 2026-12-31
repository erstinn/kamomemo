import java.net.URI
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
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
val benchmarkPictures = rootProject.layout.projectDirectory.dir("benchmark/test")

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

/**
 * ONNX Runtime for the iPhone, out of Microsoft's own NuGet package. Android gets the same version
 * from Maven. The Swift package that Microsoft used to offer has disappeared.
 */
abstract class IosOnnxRuntime : DefaultTask() {
    @get:Input
    abstract val version: Property<String>

    @get:Input
    abstract val sha256: Property<String>

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Inject
    abstract val archives: ArchiveOperations

    @get:Inject
    abstract val files: FileSystemOperations

    @TaskAction
    fun fetch() {
        val name = "microsoft.ml.onnxruntime"
        val address = "https://api.nuget.org/v3-flatcontainer/$name/${version.get()}/$name.${version.get()}.nupkg"
        val framework = temporaryDir.resolve("onnxruntime.zip")
        ZipInputStream(URI(address).toURL().openStream().buffered()).use { nupkg ->
            generateSequence { nupkg.nextEntry }.first { it.name == "runtimes/ios/native/onnxruntime.xcframework.zip" }
            framework.outputStream().use { nupkg.copyTo(it) }
        }
        val found = MessageDigest.getInstance("SHA-256").digest(framework.readBytes()).joinToString("") { "%02x".format(it) }
        check(found == sha256.get()) { "This is not the ONNX Runtime that was expected, its SHA-256 is $found" }
        files.sync {
            from(archives.zipTree(framework))
            into(output)
        }
        framework.delete()
    }
}

val iosOnnxRuntime = tasks.register<IosOnnxRuntime>("iosOnnxRuntime") {
    description = "Fetches ONNX Runtime for the iPhone app."
    version = libs.versions.onnxruntime
    sha256 = "a161fe8628ed3bf8d97915bd34063fe115f58a1b9b0f4f0baec78c62487ac3ee"
    output = layout.buildDirectory.dir("ios-frameworks")
}

val kuromojiFiles = configurations.create("kuromojiFiles") { isTransitive = false }
dependencies.add(kuromojiFiles.name, libs.kuromoji.ipadic)

val iosData = tasks.register<IosData>("iosData") {
    description = "Collects the dictionary, the tokenizer's tables and the networks for the iPhone app."
    dictionary = packedDictionary
    ocr = ocrModels
    kuromoji.from(kuromojiFiles)
    output = layout.buildDirectory.dir("ios-data")
    dependsOn(iosOnnxRuntime)
}

tasks.named<Test>("jvmTest") {
    inputs.files(packedDictionary)
    inputs.dir(ocrModels)
    inputs.dir(benchmarkPictures)
    systemProperty("kamomemo.dictionary", packedDictionary.asFile.path)
    systemProperty("kamomemo.ocr", ocrModels.asFile.path)
    systemProperty("kamomemo.benchmark", benchmarkPictures.asFile.path)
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
