// Builds and tests the app without the Android SDK, from open-source parts on Maven only.
// Run:  gradle apk        -> build/singlish-keyboard.apk
//       gradle bundle     -> build/singlish-keyboard.aab, for Google Play
//       gradle test       -> tests, plus screenshots in build/shots
import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import java.io.ByteArrayOutputStream
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.Properties
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

buildscript {
    repositories { google(); mavenCentral() }
    dependencies { classpath("com.android.tools.build:apksig:9.5.3") }
}
plugins { kotlin("jvm") version "2.2.20" }
// Google's official mirror of Maven Central comes first, because Central limits how much can be downloaded.
repositories { google(); maven("https://maven-central.storage-download.googleapis.com/maven2/"); mavenCentral() }

val app = file("../app")
val res = file("$app/src/main/res")
val out = layout.buildDirectory.get().asFile
val tool: Configuration by configurations.creating
val r8: Configuration by configurations.creating
val framework: Configuration by configurations.creating
val dex2jar: Configuration by configurations.creating
val testAar: Configuration by configurations.creating
val bundletool: Configuration by configurations.creating

dependencies {
    tool("com.android.tools.build:aapt2:9.5.3-16666295:linux@jar")
    r8("com.android.tools:r8:9.6.3")
    framework("org.robolectric:android-all:16-robolectric-13921718")
    compileOnly(files(framework))
    testImplementation(files(framework))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    bundletool("com.android.tools.build:bundletool:1.18.3")
    dex2jar("de.femtopedia.dex2jar:dex-tools:2.4.28")
    testAar("androidx.test:monitor:1.8.0@aar")
    testAar("androidx.tracing:tracing:1.1.0@aar")
    testRuntimeOnly(files(provider { testAar.map { aar -> zipTree(aar).matching { include("classes.jar") }.singleFile } }))
}

sourceSets {
    main { java.srcDir("$out/gen"); kotlin.srcDir("$app/src/main/java") }
    test { kotlin.srcDir("$app/src/test/java"); resources.srcDir("$out/testConfig") }
}
kotlin { jvmToolchain(21); compilerOptions {
    jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8
} }
java { targetCompatibility = JavaVersion.VERSION_1_8; sourceCompatibility = JavaVersion.VERSION_1_8 }

val resources by tasks.registering {
    inputs.dir("$app/src/main"); outputs.files("$out/res.ap_", "$out/res-proto.ap_", "$out/keep.pro"); outputs.dir("$out/gen"); outputs.dir("$out/testConfig")
    val ex = project.serviceOf<ExecOperations>()
    doLast {
        copy { from(zipTree(tool.singleFile)); into("$out/aapt2") }
        val aapt2 = file("$out/aapt2/aapt2").apply { setExecutable(true) }.path
        // The namespace comes from Gradle in the real project; here it is written into the manifest.
        val manifest = file("$out/AndroidManifest.xml")
        manifest.writeText(file("$app/src/main/AndroidManifest.xml").readText().replaceFirst("<manifest ", "<manifest package=\"lk.singlish.keyboard\" "))
        ex.exec { commandLine(aapt2, "compile", "--dir", res.path, "-o", "$out/res.zip") }
        ex.exec {
            commandLine(aapt2, "link", "-I", framework.singleFile.path, "--manifest", manifest.path, "-o", "$out/res.ap_",
                "--java", "$out/gen", "--proguard", "$out/keep.pro", "-A", "$app/src/main/assets", "--auto-add-overlay",
                "--min-sdk-version", "21", "--target-sdk-version", "36", "--version-code", "9", "--version-name", "0.7", "$out/res.zip")
        }
        // The same resources in the form that an app bundle for Google Play needs.
        ex.exec {
            commandLine(aapt2, "link", "--proto-format", "-I", framework.singleFile.path, "--manifest", manifest.path, "-o", "$out/res-proto.ap_",
                "-A", "$app/src/main/assets", "--auto-add-overlay",
                "--min-sdk-version", "21", "--target-sdk-version", "36", "--version-code", "9", "--version-name", "0.7", "$out/res.zip")
        }
        file("$out/testConfig/com/android/tools").mkdirs()
        file("$out/testConfig/com/android/tools/test_config.properties").writeText(
            "android_merged_manifest=${manifest.path}\nandroid_resource_apk=$out/res.ap_\nandroid_merged_assets=$app/src/main/assets\nandroid_custom_package=lk.singlish.keyboard\n")
    }
}
tasks.named("compileKotlin") { dependsOn(resources) }
tasks.named("compileJava") { dependsOn(resources) }
tasks.named("processTestResources") { dependsOn(resources) }
tasks.test {
    workingDir = app
    maxHeapSize = "3g"
    systemProperty("robolectric.graphicsMode", "NATIVE")
    systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
    systemProperty("shots", "$out/shots")
    testLogging { events("passed", "failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// Tests the code inside the finished APK, after shrinking, not only the code before it.
val smoke: SourceSet by sourceSets.creating { kotlin.srcDir("$app/src/smoke/java"); resources.srcDir("$out/testConfig") }
configurations["smokeImplementation"].extendsFrom(configurations["testImplementation"])
configurations["smokeRuntimeOnly"].extendsFrom(configurations["testRuntimeOnly"])
dependencies { "smokeCompileOnly"(sourceSets.main.get().output) }
val unpackApk by tasks.registering(JavaExec::class) {
    dependsOn("apk")
    classpath(dex2jar); mainClass = "com.googlecode.dex2jar.tools.Dex2jarCmd"
    args("--force", "-o", "$out/shipped.jar", "$out/singlish-keyboard.apk")
}
tasks.named("processSmokeResources") { dependsOn(resources) }
val smokeTest by tasks.registering(Test::class) {
    dependsOn(unpackApk)
    testClassesDirs = smoke.output.classesDirs
    classpath = files("$out/shipped.jar") + smoke.runtimeClasspath
    workingDir = app; maxHeapSize = "3g"
    jvmArgs("-XX:+UnlockDiagnosticVMOptions", "-XX:-BytecodeVerificationRemote") // dex2jar output has no stack maps
    systemProperty("robolectric.graphicsMode", "NATIVE")
    systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
    testLogging { events("passed", "failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// The Android file code that runs in the tests reaches into java.io.
tasks.withType<Test>().configureEach { jvmArgs("--add-opens=java.base/java.io=ALL-UNNAMED") }

val apk by tasks.registering {
    dependsOn("jar")
    val ex = project.serviceOf<ExecOperations>()
    doLast {
        val stdlib = configurations["runtimeClasspath"].files
        delete("$out/dex"); mkdir("$out/dex")
        // Shrink only: rewriting the code as well would save a few KB, and this way the APK stays close to what the tests run.
        file("$out/extra.pro").writeText("-dontoptimize\n-repackageclasses lk.singlish.keyboard.internal\n")
        ex.exec {
            commandLine(listOf("java", "-Xmx3g", "-cp", r8.asPath, "com.android.tools.r8.R8", "--release", "--pg-map-output", "$out/mapping.txt", "--min-api", "21", "--output", "$out/dex",
                "--lib", framework.singleFile.path,
                // The framework jar has almost no java.* classes. Without them R8 cannot see that run(), iterator() and
                // the like are called by the system, and removes them: that crashed version 0.1.
                "--lib", System.getProperty("java.home"), "--pg-conf", "$out/keep.pro", "--pg-conf", "$out/extra.pro",
                tasks.named<Jar>("jar").get().archiveFile.get().asFile.path) + stdlib.map { it.path })
        }
        // Stored files are padded so their data starts on a 4-byte boundary, as Android 11+ requires.
        val unsigned = file("$out/unsigned.apk")
        val sink = ByteArrayOutputStream()
        ZipOutputStream(sink).use { zip ->
            fun put(name: String, data: ByteArray, store: Boolean) {
                val e = ZipEntry(name).apply { time = 315532800000L + 86400000L }
                if (store) {
                    e.method = ZipEntry.STORED; e.size = data.size.toLong(); e.compressedSize = e.size
                    e.crc = CRC32().apply { update(data) }.value
                    zip.flush()
                    val start = sink.size() + 30 + name.toByteArray().size
                    val pad = (4 - (start + 4) % 4) % 4
                    e.extra = byteArrayOf(0x35, 0xD9.toByte(), pad.toByte(), 0) + ByteArray(pad)
                }
                zip.putNextEntry(e); zip.write(data); zip.closeEntry()
            }
            ZipFile("$out/res.ap_").use { z ->
                z.entries().asSequence().forEach { put(it.name, z.getInputStream(it).readBytes(), it.name == "resources.arsc") }
            }
            put("classes.dex", file("$out/dex/classes.dex").readBytes(), false)
        }
        unsigned.writeBytes(sink.toByteArray())
        // The key is never in the repository. Without signing.properties a throwaway key is made for this build folder.
        val signing = Properties().apply { file("../signing.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
        val password = signing.getProperty("password") ?: "throwaway"
        val alias = signing.getProperty("keyAlias") ?: "throwaway"
        val keyFile = signing.getProperty("storeFile")?.let { file("../$it") } ?: file("$out/throwaway.jks")
        if (!keyFile.exists()) ex.exec {
            check(signing.isEmpty) { "signing.properties names a key file that does not exist: $keyFile" }
            commandLine("${System.getProperty("java.home")}/bin/keytool", "-genkeypair", "-keystore", keyFile.path, "-storetype", "PKCS12", "-storepass", password,
                "-alias", alias, "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000", "-dname", "CN=Throwaway")
        }
        val store = KeyStore.getInstance("PKCS12").apply { keyFile.inputStream().use { load(it, password.toCharArray()) } }
        val signer = ApkSigner.SignerConfig.Builder("key", store.getKey(alias, password.toCharArray()) as PrivateKey,
            listOf(store.getCertificate(alias) as X509Certificate)).build()
        val done = file("$out/singlish-keyboard.apk")
        ApkSigner.Builder(listOf(signer)).setInputApk(unsigned).setOutputApk(done).setMinSdkVersion(21)
            .setV1SigningEnabled(true).setV2SigningEnabled(true).setV3SigningEnabled(true).build().sign()
        val check = ApkVerifier.Builder(done).build().verify()
        check(check.isVerified) { "Signature problem: ${check.allErrors}" }
        println("APK ${done.length() / 1024} KB, v1=${check.isVerifiedUsingV1Scheme} v2=${check.isVerifiedUsingV2Scheme} v3=${check.isVerifiedUsingV3Scheme}")
    }
}

// The bundle holds the same shrunk code as the APK. Google Play takes only bundles, signed with the upload key.
val bundle by tasks.registering {
    dependsOn("apk")
    val ex = project.serviceOf<ExecOperations>()
    doLast {
        val done = file("$out/singlish-keyboard.aab"); done.delete()
        ZipOutputStream(file("$out/base.zip").outputStream()).use { zip ->
            fun put(name: String, data: ByteArray) { zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry() }
            ZipFile("$out/res-proto.ap_").use { z ->
                z.entries().asSequence().forEach { put(if (it.name == "AndroidManifest.xml") "manifest/${it.name}" else it.name, z.getInputStream(it).readBytes()) }
            }
            put("dex/classes.dex", file("$out/dex/classes.dex").readBytes())
        }
        // By default Play leaves out the languages the phone is not set to. The app has its own language choice, so it needs both.
        val config = file("$out/bundle.json").apply { writeText("""{"optimizations": {"splitsConfig": {"splitDimension": [{"value": "LANGUAGE", "negate": true}]}}}""") }
        ex.exec {
            commandLine("java", "-cp", bundletool.asPath, "com.android.tools.build.bundletool.BundleToolMain", "build-bundle", "--config=$config", "--modules=$out/base.zip", "--output=$done",
                "--metadata-file=com.android.tools.build.obfuscation/proguard.map:$out/mapping.txt")
        }
        // The upload key is never in the repository. Without upload.properties the bundle stays unsigned.
        val upload = Properties().apply { file("../upload.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
        if (upload.isEmpty) return@doLast println("Unsigned bundle: no upload.properties")
        ex.exec {
            environment("UPLOAD_PASSWORD", upload.getProperty("password"))
            commandLine("${System.getProperty("java.home")}/bin/jarsigner", "-keystore", file("../${upload.getProperty("storeFile")}").path, "-storepass:env", "UPLOAD_PASSWORD",
                "-sigalg", "SHA256withRSA", "-digestalg", "SHA-256", done.path, upload.getProperty("keyAlias"))
        }
        println("AAB ${done.length() / 1024} KB, signed")
    }
}

inline fun <reified T : Any> Project.serviceOf(): T = (this as org.gradle.api.internal.project.ProjectInternal).services.get(T::class.java)
