// SPDX-FileCopyrightText: © 2026 Aurelis

import java.util.HexFormat
import java.util.Properties
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

/**
 * Signing details, kept out of the repository in `keystore.properties`
 * (see keystore.properties.example). Absent on a fresh checkout, in which case
 * the release build still runs and simply comes out unsigned rather than
 * failing — only whoever holds the key can produce a shippable APK.
 */
val signing = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val lastfmApiKey: String = (
    localProps.getProperty("LASTFM_API_KEY")
        ?: System.getenv("LASTFM_API_KEY")
        ?: ""
    ).trim()
val lastfmSecret: String = (
    localProps.getProperty("LASTFM_SECRET")
        ?: System.getenv("LASTFM_SECRET")
        ?: ""
    ).trim()
/*
 * Google Drive OAuth client IDs. The sign-in redirect is `<applicationId>:/oauth2redirect`,
 * so each package needs its own "Android" OAuth client in Google Cloud: prod
 * (com.music.aurelis) reads GOOGLE_DRIVE_CLIENT_ID and dev (com.dev.aurelis) reads
 * GOOGLE_DRIVE_CLIENT_ID_DEV. There is deliberately no fallback between them: a client
 * registered for the other package would fail at Google with a redirect mismatch.
 */
val googleDriveClientId: String = (
    localProps.getProperty("GOOGLE_DRIVE_CLIENT_ID")
        ?: System.getenv("GOOGLE_DRIVE_CLIENT_ID")
        ?: ""
    ).trim()
val googleDriveClientIdDev: String = (
    localProps.getProperty("GOOGLE_DRIVE_CLIENT_ID_DEV")
        ?: System.getenv("GOOGLE_DRIVE_CLIENT_ID_DEV")
        ?: ""
    ).trim()

/*
 * The service that checks this app's hardware key attestation and issues addon
 * tokens. Disabled unless the build explicitly opts into an HTTPS issuer.
 * Protected addons must trust that issuer's signing key.
 */
val addonAuthServer: String = (
    localProps.getProperty("ADDON_AUTH_SERVER")
        ?: System.getenv("ADDON_AUTH_SERVER")
        ?: ""
    ).trim().trimEnd('/')

/*
 * Base HTTPS URL of the Vercel delivery endpoint serving `/api/aui2/manifest`
 * and `/api/aui2/download` for on-demand AI models from `ed0668822/Aurelis-AI-Models`.
 */
val aui2ModelsBaseUrl: String = (
    localProps.getProperty("AUI2_MODELS_BASE_URL")
        ?: System.getenv("AUI2_MODELS_BASE_URL")
        ?: "https://aurelis-model-hub.vercel.app"
    ).trim().trimEnd('/')

// See the root build.gradle.kts: one version for the phone and its watch app.
val betaSuffix = rootProject.extra["aurelisBetaSuffix"] as String
// Obtained separately from the Discord Developer Portal; never committed.
val discordSocialSdk = file("libs/discord_partner_sdk.aar")

// Aurelis distributes ARM64 APKs by default and supports dedicated ARM32 (armeabi-v7a)
// APKs via -Paurelis.abis=armeabi-v7a. Never silently build a universal APK or mix ABIs:
// each build compiles and packages only its requested architecture.
val requestedAbis = (providers.gradleProperty("aurelis.abis").orNull ?: "arm64-v8a")
    .split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
val supportedAbis = setOf("arm64-v8a", "armeabi-v7a", "x86_64")
require(requestedAbis.isNotEmpty() && requestedAbis.all { it in supportedAbis }) {
    "Invalid -Paurelis.abis: use " + supportedAbis.sorted().joinToString(",")
}
val isArm32Only = requestedAbis == listOf("armeabi-v7a")
val supports64BitIntelligence = !isArm32Only
val includeDiscordSdk = discordSocialSdk.isFile && !isArm32Only

// AUI 2.0 notices + optional build-time model bundling (disabled by default for lightweight APKs;
// pass -Paurelis.bundleAui2Models=true to bundle offline ONNX/LiteRT models inside APK assets).
val prepareAui2Models = tasks.register<PrepareAui2Models>("prepareAui2Models") {
    sourceModelsDir.set(layout.projectDirectory.dir("aui2-models"))
    noticesDir.set(layout.projectDirectory.dir("model-notices/aui2"))
    bundleModels.set(
        providers.gradleProperty("aurelis.bundleAui2Models")
            .map { it.equals("true", ignoreCase = true) }
            .orElse(false),
    )
    functionGemmaUrl.set(providers.gradleProperty("aurelisFunctionGemmaUrl"))
    functionGemmaSha256.set(providers.gradleProperty("aurelisFunctionGemmaSha256"))
    outputDirectory.set(layout.buildDirectory.dir("generated/aui2Models/packagedAssets"))
}
androidComponents {
    onVariants { variant ->
        checkNotNull(variant.sources.assets).addGeneratedSourceDirectory(
            prepareAui2Models,
            PrepareAui2Models::outputDirectory,
        )
    }
}

@DisableCachingByDefault(because = "Verified AUI 2.0 model assets are staged directly in build output")
abstract class PrepareAui2Models : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceModelsDir: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val noticesDir: DirectoryProperty

    @get:Input
    abstract val bundleModels: Property<Boolean>

    @get:Input
    @get:Optional
    abstract val functionGemmaUrl: Property<String>

    @get:Input
    @get:Optional
    abstract val functionGemmaSha256: Property<String>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun prepare() {
        val srcDir = sourceModelsDir.get().asFile
        val outDir = outputDirectory.dir("aurelis_models").get().asFile
        check(outDir.isDirectory || outDir.mkdirs()) { "Unable to create AUI 2.0 assets directory" }
        val notices = noticesDir.get().asFile
        for (noticeName in listOf("manifest.json", "NOTICES.txt")) {
            val noticeSrc = notices.resolve(noticeName)
            check(noticeSrc.isFile) { "Missing AUI 2.0 notice file: ${noticeSrc.path}" }
            Files.copy(noticeSrc.toPath(), outDir.resolve(noticeName).toPath(), StandardCopyOption.REPLACE_EXISTING)
        }

        if (!bundleModels.get()) {
            outDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name != "manifest.json" && file.name != "NOTICES.txt") {
                    file.delete()
                }
            }
            return
        }

        val pinnedArtifacts = linkedMapOf(
            "balanced_music_ranker_fp32.onnx" to (629_897L to "5a95e4ccba5f1651f3a0bd40a671c1c9cf99a043d33d1ae8ea245c835b5c51c7"),
            "ced_tiny_int8.onnx" to (10_081_809L to "f83bacdacef1cc4a0afd6d86bf5582f0ccaef297879937af2912a72d08fc017b"),
        )

        for ((fileName, expected) in pinnedArtifacts) {
            val (expectedBytes, expectedSha) = expected
            val source = srcDir.resolve(fileName)
            check(source.isFile) { "Missing pinned AUI 2.0 artifact: ${source.path}" }
            val dest = outDir.resolve(fileName)
            if (!matches(dest, expectedBytes, expectedSha)) {
                check(matches(source, expectedBytes, expectedSha)) {
                    "Pinned AUI 2.0 artifact failed SHA-256 verification: $fileName"
                }
                Files.copy(source.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
                check(matches(dest, expectedBytes, expectedSha)) {
                    "Copied AUI 2.0 artifact failed verification: $fileName"
                }
            }
        }

        // Optional build-time bundling of FunctionGemma 270M LiteRT-LM (~288 MiB):
        // uses a local staged file if present, or fetches from HTTPS when both Gradle properties are supplied.
        val gemmaFileName = "functiongemma_270m_aurelis_int8.litertlm"
        val gemmaLocal = srcDir.resolve(gemmaFileName)
        val gemmaDest = outDir.resolve(gemmaFileName)
        val expectedGemmaSha = functionGemmaSha256.orNull?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val gemmaUrl = functionGemmaUrl.orNull?.trim()?.takeIf { it.isNotEmpty() }

        when {
            gemmaLocal.isFile -> {
                if (expectedGemmaSha != null) {
                    check(sha256(gemmaLocal) == expectedGemmaSha) {
                        "Local $gemmaFileName failed SHA-256 verification"
                    }
                }
                if (!gemmaDest.isFile || gemmaDest.length() != gemmaLocal.length()) {
                    Files.copy(gemmaLocal.toPath(), gemmaDest.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }
            gemmaUrl != null && expectedGemmaSha != null -> {
                if (!gemmaDest.isFile || sha256(gemmaDest) != expectedGemmaSha) {
                    val uri = URI.create(gemmaUrl)
                    check(uri.scheme == "https") { "FunctionGemma model URL must use HTTPS" }
                    val partial = Files.createTempFile(outDir.toPath(), "fg-", ".part").toFile()
                    var connection: HttpURLConnection? = null
                    try {
                        val request = (uri.toURL().openConnection() as HttpURLConnection).apply {
                            instanceFollowRedirects = true
                            connectTimeout = 20_000
                            readTimeout = 60_000
                            setRequestProperty("Accept-Encoding", "identity")
                        }
                        connection = request
                        check(request.responseCode == HttpURLConnection.HTTP_OK) {
                            "Unable to fetch $gemmaFileName (HTTP ${request.responseCode})"
                        }
                        request.inputStream.use { input ->
                            partial.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                        }
                        check(sha256(partial) == expectedGemmaSha) {
                            "Downloaded $gemmaFileName failed SHA-256 verification"
                        }
                        Files.move(partial.toPath(), gemmaDest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                    } finally {
                        connection?.disconnect()
                        partial.delete()
                    }
                }
            }
            else -> {
                if (gemmaDest.exists()) gemmaDest.delete()
            }
        }
    }

    private fun matches(file: java.io.File, expectedBytes: Long, expectedSha: String): Boolean =
        file.isFile && file.length() == expectedBytes && sha256(file) == expectedSha

    private fun sha256(file: java.io.File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return HexFormat.of().formatHex(digest.digest())
    }
}

android {
    androidResources {
        noCompress += listOf("onnx", "litertlm")
        if (isArm32Only) {
            ignoreAssetsPattern =
                "!asi_lab_fp32.onnx.gz:!.svn:!.git:!.ds_store:!*.scc:.*:!CVS:!thumbs.db:!picasa.ini:!*~"
        }
    }
    namespace = "com.music.aurelis"
    // InnerTubeX's AAR requires compiling against 37; targetSdk (runtime behaviour) stays 36.
    compileSdk = 37
    // Keep CI's validated native toolchain aligned with AGP's required revision.
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.music.aurelis"
        // 26 keeps reach wide; real-time blur (RenderEffect) kicks in on API 31+,
        // Haze falls back to a translucent scrim below that.
        minSdk = 26
        targetSdk = 36
        versionCode = rootProject.extra["aurelisVersionCode"] as Int
        versionName = rootProject.extra["aurelisVersionName"] as String
        buildConfigField("boolean", "DISCORD_SDK_BUNDLED", includeDiscordSdk.toString())
        buildConfigField("boolean", "AUI2_SUPPORTED_64BIT", supports64BitIntelligence.toString())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        externalNativeBuild {
            cmake {
                arguments += "-DAURELIS_DISCORD_SDK=${if (includeDiscordSdk) "ON" else "OFF"}"
            }
        }

        // Last.fm and Google Drive OAuth client IDs are supplied locally and never committed.
        buildConfigField("String", "LASTFM_API_KEY", "\"${lastfmApiKey.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
        buildConfigField("String", "LASTFM_SECRET", "\"${lastfmSecret.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
        buildConfigField("String", "GOOGLE_DRIVE_CLIENT_ID", "\"${googleDriveClientId.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
        buildConfigField(
            "String",
            "ADDON_AUTH_URL",
            "\"${addonAuthServer.replace("\\", "\\\\").replace("\"", "\\\"")}\"",
        )
        buildConfigField(
            "String",
            "AUI2_MODELS_BASE_URL",
            "\"${aui2ModelsBaseUrl.replace("\\", "\\\\").replace("\"", "\\\"")}\"",
        )
        // Which release assets are this app's: the phone and TV APKs ship in
        // the same GitHub release, told apart by file name. See
        // AppUpdateChecker.apkAssetUrl.
        buildConfigField("String", "UPDATE_APK_PREFIX", "\"Aurelis-\"")
    }

    splits {
        abi {
            isEnable = true
            reset()
            include(*requestedAbis.toTypedArray())
            isUniversalApk = false
        }
    }

    // The phone <-> watch protocol, one file shared with the watch app so the
    // two cannot drift. See wearos/protocol/.../WearProtocol.kt.
    sourceSets {
        getByName("main") {
            java.srcDir("../wearos/protocol")
            java.srcDir(if (supports64BitIntelligence) "src/litertEnabled/java" else "src/litertDisabled/java")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    // applicationId can only be overridden per flavor, not per build type, so a
    // dev/prod dimension exists purely to let both sit installed side by side
    // on the same device instead of the dev build overwriting the prod one.
    flavorDimensions += "env"
    productFlavors {
        create("dev") {
            dimension = "env"
            applicationId = "com.dev.aurelis"
            resValue("string", "app_name", "Aurelis Music Dev")
            // Overrides the defaultConfig value: this package has its own OAuth client.
            buildConfigField("String", "GOOGLE_DRIVE_CLIENT_ID", "\"${googleDriveClientIdDev.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
        }
        create("prod") {
            dimension = "env"
            // Matches defaultConfig — this is the package already shipped/installed.
        }
    }

    signingConfigs {
        // Both halves have to be there, not just the properties file: it *names*
        // the keystore rather than containing it, and both are gitignored
        // separately, so a checkout can easily end up with the one and not the
        // other. A signing config pointing at a keystore that is not on disk
        // fails the release build outright at validateSigningRelease — which is
        // exactly the failure the unsigned fallback above exists to avoid, so
        // the keystore has to be looked for rather than assumed.
        val store = signing.getProperty("storeFile")?.let { rootProject.file(it) }
        if (store != null && store.exists()) {
            create("release") {
                storeFile = store
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            if (betaSuffix.isNotEmpty()) versionNameSuffix = "-$betaSuffix"
        }
        release {
            // Carried here too — see [betaSuffix]. A sideloaded beta is a
            // release build, and it is the one that most needs the marker.
            if (betaSuffix.isNotEmpty()) versionNameSuffix = "-$betaSuffix"
            /*
             * On for what it does to speed, not size. Compose is written to be
             * run through R8 — without it every composable keeps the debug-era
             * shape the compiler emits, and the whole UI runs measurably slower.
             *
             * Nothing is renamed (-dontobfuscate), and every library that reaches
             * for classes by name — Rhino running YouTube's player JavaScript,
             * NewPipe, InnerTubeX, QuickJS, SMBJ and BouncyCastle, ONNX's JNI,
             * protobuf-lite, Ktor — is kept whole: see proguard-rules.pro. What R8
             * is left to optimise is Compose, Media3, coroutines and our own
             * code, which is where the time goes. Checked on a device through the
             * `benchmark` build type below before it ships.
             */
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Null without a keystore to sign with: the build then produces
            // app-release-unsigned.apk instead of failing outright.
            signingConfig = signingConfigs.findByName("release")
        }
        /*
         * The release build, installable next to the dev and prod apps: same R8,
         * same non-debuggable runtime, signed with the debug key under its own
         * package so it never replaces either. For measuring startup the way
         * users get it and for checking that shrinking broke nothing — a debug
         * build is interpreted and verified at runtime and says little about
         * either. `./gradlew installDevBenchmark`.
         */
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".benchmark"
            matchingFallbacks += listOf("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        resources {
            // SMBJ's BouncyCastle and jspecify both ship this descriptor.
            excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            // The three BouncyCastle jars (bcprov, bcutil, bcpkix) ship one licence between them.
            pickFirsts += setOf("META-INF/LICENSE.md", "META-INF/LICENSE.txt", "META-INF/NOTICE.md")
        }
    }
    buildFeatures {
        resValues = true
        compose = true
        buildConfig = true
        prefab = includeDiscordSdk
    }
    testOptions {
        unitTests {
            // Unit tests run against a stub android.jar whose methods throw
            // rather than return. That is the right default for anything whose
            // behaviour depends on the framework, and wrong for android.util.Log
            // — which [TrackLog] calls on every decision the source layer makes,
            // so a test of that layer fails on the logging rather than on the
            // logic it was written to check.
            isReturnDefaultValues = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

/*
 * NewPipeExtractor ships its own org.schabi.newpipe.extractor.utils.Utils, and
 * app/src/main/java carries a patched copy at the same package path (see that
 * file for why it exists). A debug build keeps project and library dex separate,
 * so the project copy simply wins at class-load time and the two coexist; a
 * release build merges every input into one dex set, where D8 rejects the
 * duplicate type outright ("Utils is defined multiple times"). So the library's
 * copy is stripped from its jar before it reaches dexing, leaving exactly one
 * definition of the class in the build.
 *
 * The artifact is resolved on its own and non-transitive purely to re-jar it;
 * the transitive dependencies it would otherwise have carried are declared by
 * hand in the dependencies block below, since dropping the module drops them too.
 */
val newPipeExtractorRaw: Configuration by configurations.creating {
    isTransitive = false
    isCanBeConsumed = false
}
dependencies {
    newPipeExtractorRaw("com.github.TeamNewPipe:NewPipeExtractor:v0.26.3")
}
val newPipeExtractorStripped = tasks.register<org.gradle.api.tasks.bundling.Jar>(
    "stripNewPipeExtractorUtils"
) {
    archiveFileName.set("NewPipeExtractor-v0.26.3-noutils.jar")
    destinationDirectory.set(layout.buildDirectory.dir("stripped-libs"))
    from(provider { newPipeExtractorRaw.map { zipTree(it) } }) {
        // The class itself, plus any nested or synthetic siblings the upstream
        // compiler emitted alongside it, so nothing from the jar's Utils survives.
        exclude("org/schabi/newpipe/extractor/utils/Utils.class")
        exclude("org/schabi/newpipe/extractor/utils/Utils\$*.class")
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":sharedUi"))
    implementation(project(":stream-intelligence"))
    if (includeDiscordSdk) implementation(files(discordSocialSdk))

    // ---- On-device FunctionGemma routing (LiteRT-LM; 64-bit builds only) ----
    if (supports64BitIntelligence) {
        implementation("com.google.ai.edge.litertlm:litertlm-android:0.16.1")
    }

    // ---- Compose (Material 3) ----
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    // Pinned above the BOM's 1.7.6: [IosOverscroll] uses OverscrollFactory,
    // which that version doesn't have. Newer foundation alongside the BOM's
    // older ui/material3 is a combination Compose supports deliberately —
    // foundation depends on ui, not the reverse — and this exact pairing was
    // already in effect (foundation was reaching 1.10.0 transitively through
    // the liquid-glass library before that dependency was removed).
    implementation("androidx.compose.foundation:foundation:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    // ProcessLifecycleOwner: whether the app is on screen, for the open-app count.
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
    // The scheduled check behind "Keep playlists updated"; see PlaylistSync.
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // ---- Media playback: Media3 / ExoPlayer ----
    implementation("androidx.media3:media3-exoplayer:1.11.0")
    implementation("androidx.media3:media3-session:1.11.0")
    implementation("androidx.media3:media3-common:1.11.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.11.0")
    // Audio is progressive, but Apple serves its motion artwork as HLS — this
    // is what lets the animated sleeve play it. See CanvasArtworkPlayer.
    implementation("androidx.media3:media3-exoplayer-hls:1.11.0")
    // Source modules hand back manifests rather than files, and which kind is
    // the backend's choice, not ours: the Tidal one served `.m3u8` until
    // September 2026 and `.mpd` after it, for the same track and the same
    // request. Without this artifact a DASH manifest is not merely unplayed —
    // DefaultMediaSourceFactory cannot build a source for it, falls back to
    // progressive, and the extractors try to sniff XML as audio
    // (ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED). See withResolvedStreamType.
    implementation("androidx.media3:media3-exoplayer-dash:1.11.0")
    implementation("androidx.media3:media3-transformer:1.11.0")
    implementation("androidx.media3:media3-effect:1.11.0")
    // FFmpeg audio decoding for what the phone has no decoder of its own for:
    // ALAC on every phone, and AC-4, E-AC-3 / AC-3 (Dolby Atmos music),
    // TrueHD and DTS on phones without Dolby or DTS licensed in. Added as the
    // *last* audio renderer in silenceSkippingRenderers, so a platform decoder
    // still wins wherever one exists. No artifact: the extension's Java half is
    // vendored under app/src/main/java/androidx/media3/decoder/ffmpeg, and
    // libffmpegJNI.so under src/main/jniLibs is built from librempeg (the only
    // FFmpeg line with an AC-4 decoder) by native/ffmpeg/build.sh. It needs
    // media3-decoder, which media3-exoplayer already brings.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.9.0")

    // ---- Images: Coil 3 + Palette (dominant colors for the mesh gradient) ----
    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")
    // Title logos are PNG, but artist signatures are usually SVG — without
    // this Coil can't decode them (see ArtistSignatureRepository).
    implementation("io.coil-kt.coil3:coil-svg:3.0.4")
    // SF Symbols as Compose vectors, for the iOS-style settings and menus (as Convx uses).
    // Without its own dependencies: it asks for Compose 1.12, which needs a newer Android
    // Gradle plugin than this build, and the plain ImageVectors used here need nothing
    // the app's own Compose doesn't already have.
    implementation("com.github.cosmictaserdev-creator.Jetpack_SF_Symbols:sfsymbols-android:1.1.1") {
        isTransitive = false
    }
    implementation("androidx.palette:palette-ktx:1.0.0")

    // ---- Frosted glass / progressive blur (Telegram-style bars) ----
    implementation("dev.chrisbanes.haze:haze:1.3.1")
    implementation("dev.chrisbanes.haze:haze-materials:1.3.1")

    // ---- QR encoding, for the party invite ----
    // `core` only: the `android-core`/`zxing-android-embedded` artifacts bring
    // a camera scanner and an Activity with it, and nothing here reads a code —
    // a party is joined by tapping somebody else's link or typing six
    // characters. This produces the bit matrix; the drawing is ours, in
    // [com.music.aurelis.ui.components.QrCode], so the result is styled like
    // the rest of the app rather than a stock black-and-white bitmap.
    implementation("com.google.zxing:core:3.5.3")

    // ---- Markdown rendering (release notes in the update dialog) ----
    // Pure Compose, not an AndroidView wrapper — needed so the text composes
    // correctly under the dialog's Haze blur.
    implementation("com.halilibo.compose-richtext:richtext-ui-material3:0.20.0")
    implementation("com.halilibo.compose-richtext:richtext-commonmark:0.20.0")

    // ---- Innertube (YouTube Music) client: Ktor + kotlinx.serialization ----
    // Ktor and serialization are held at InnerTubeX's versions (below) so the
    // upgrade it forces is explicit rather than resolved behind our backs.
    implementation("io.ktor:ktor-client-core:3.5.2")
    implementation("io.ktor:ktor-client-okhttp:3.5.2")
    implementation("io.ktor:ktor-client-content-negotiation:3.5.2")
    implementation("io.ktor:ktor-serialization-kotlinx-json:3.5.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")

    // ---- Discord Rich Presence: the gateway is a WebSocket, so Ktor needs the plugin ----
    implementation("io.ktor:ktor-client-websockets:3.5.2")

    // ---- YouTube stream extraction: live-benchmarked client catalog + cipher tiers ----
    implementation("com.github.MetrolistGroup.innertubex:innertubex-android:v0.14.0")

    // ---- Stream resolution: NewPipe solves YouTube's signature + `n` throttling ----
    // Pinned to v0.26.3, not the newer v0.26.4: v0.26.4's player-JS parser fails with
    // "Could not parse deobfuscation function" on the current player build, which blocks
    // WEB_REMIX's ciphered formats entirely. v0.26.3 solves the same signatures cleanly
    // against the same player JS — confirmed side by side against PixelMusic-ref, which
    // pins v0.26.3 and doesn't hit the parse failure.
    //
    // Consumed as a stripped jar rather than as the module, so its own
    // Utils.class does not reach dexing. See newPipeExtractorStripped above; the
    // transitive dependencies the module would have brought are listed here
    // because dropping its artifact drops them too. If the version changes,
    // re-derive this list with
    //   ./gradlew :app:dependencies --configuration prodReleaseRuntimeClasspath
    implementation(files(newPipeExtractorStripped))
    implementation("com.github.TeamNewPipe:nanojson:e9d656ddb49a412a5a0a5d5ef20ca7ef09549996")
    implementation("org.jsoup:jsoup:1.22.2")
    implementation("com.google.code.findbugs:jsr305:3.0.2")
    implementation("com.google.protobuf:protobuf-javalite:4.35.0")
    implementation("org.mozilla:rhino:1.8.1")
    implementation("org.mozilla:rhino-engine:1.8.1")

    // ---- Auth/session storage ----
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // ---- JS module execution: QuickJS VM for style source plugins ----
    // Held at InnerTubeX's version; the same VM runs QuickJsExecutor's module sources.
    implementation("io.github.dokar3:quickjs-kt-android:1.0.14")

    // ---- SMB file shares: pure-Java SMB2/3 client (listing + streaming) ----
    implementation("com.hierynomus:smbj:0.15.0")

    // ---- Automix: on-device beat/downbeat model (Beat This!, MIT-licensed) ----
    // The full android artifact, not onnxruntime-mobile: mobile only loads .ort
    // files, which would put an offline conversion step between the model and
    // the app for a saving that does not matter in a self-distributed APK.
    // One full runtime supplies AutoMix and all operators used by AUI 2.0.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.28.0")
    implementation("com.github.wendykierp:JTransforms:3.1")

    // ---- Casting: Google Cast sender + the route discovery it sits on ----
    // The framework and the router only. media3-cast is left out on purpose:
    // its CastPlayer hands the receiver whatever URI a MediaItem carries, and
    // ours are `aurelis://` addresses that only the service's resolver can
    // turn into a real stream — see [com.music.aurelis.playback.cast.CastPlayback].
    implementation("com.google.android.gms:play-services-cast-framework:22.2.0")
    implementation("androidx.mediarouter:mediarouter:1.8.1")

    // ---- The watch app (wearos/): Data Layer state out, commands in ----
    // See com.music.aurelis.wear.WearBridge. Rides on the Play services base
    // the Cast framework already brings, so it adds very little.
    implementation("com.google.android.gms:play-services-wearable:20.0.1")
    // Opens the watch app after an update, so its install prompt is on screen.
    implementation("androidx.wear:wear-remote-interactions:1.1.0")

    // ---- "Aurelis for Wear OS": the first install onto a watch ----
    // Without the Play Store only ADB can install on a watch, so this phone is
    // the ADB client, over the watch's Wireless debugging — see WatchInstaller.
    // GPL-3.0/Apache-2.0 dual-licensed. Its own BouncyCastle (jdk15to18) is the
    // same classes as the jdk18on one SMBJ already brings, so it is excluded;
    // bcpkix supplies the certificate the ADB client identifies itself with.
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1") {
        exclude(group = "org.bouncycastle")
    }
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.85")

    testImplementation("junit:junit:4.13.2")
    // A real HTTP server for the addon tests. The addon protocol is entirely
    // "what does this app send, and what does it do with what comes back", and
    // a hand-rolled fake of the client would be a test of the fake. Pinned to
    // the OkHttp version already on the runtime classpath.
    testImplementation("com.squareup.okhttp3:mockwebserver:5.3.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4:1.10.0")
}

/*
 * A debug APK lands on the device uncompiled — `dumpsys package dexopt` reports
 * it as run-from-apk — so every launch verifies the whole app's classes at
 * runtime before a line of our code runs. Measured on the BlueStacks box, that
 * was about two seconds of every cold start and most of why the dev build felt
 * so much slower than a release one. `verify` is the cheapest filter that
 * removes it (~15s once per install), and unlike `speed` it leaves the debug
 * build debuggable exactly as before.
 *
 * Runs after `installDevDebug` from the command line. Android Studio's Run
 * button deploys on its own and never reaches this task, so from there run
 * `./gradlew verifyDevInstall` after installing.
 */
val verifyDevInstall = tasks.register("verifyDevInstall") {
    group = "install"
    description = "Pre-verifies the installed dev build on every connected device."
    val adb = androidComponents.sdkComponents.adb
    doLast {
        val adbPath = adb.get().asFile.absolutePath
        val serials = ProcessBuilder(adbPath, "devices").start()
            .inputStream.bufferedReader().readLines()
            .drop(1)
            .mapNotNull { line -> line.split('\t').takeIf { it.size == 2 && it[1] == "device" }?.get(0) }
        serials.forEach { serial ->
            logger.lifecycle("verifyDevInstall: compiling com.dev.aurelis on $serial")
            ProcessBuilder(
                adbPath, "-s", serial, "shell", "cmd", "package", "compile",
                "-m", "verify", "-f", "com.dev.aurelis",
            ).inheritIO().start().waitFor()
        }
    }
}
tasks.matching { it.name == "installDevDebug" }.configureEach { finalizedBy(verifyDevInstall) }

/**
 * A005: validates Android app identity and native build wiring at configuration
 * level, without requiring an emulator or exposing signing credentials.
 * Run with :app:verifyAurelisBuildIdentity before assembling release APKs.
 */
tasks.register("verifyAurelisBuildIdentity") {
    group = "verification"
    description = "Verify Aurelis namespace, package IDs, version, ABI and native build targets"
    doLast {
        check(android.namespace == "com.music.aurelis") {
            "Aurelis Android namespace must remain com.music.aurelis"
        }
        check(android.defaultConfig.applicationId == "com.music.aurelis") {
            "Production package must remain com.music.aurelis to preserve app updates"
        }
        check(android.productFlavors.findByName("dev")?.applicationId == "com.dev.aurelis") {
            "Developer package must remain com.dev.aurelis"
        }
        check(android.defaultConfig.versionCode != null && android.defaultConfig.versionCode!! > 0) {
            "Aurelis versionCode must be positive"
        }
        check(!android.defaultConfig.versionName.isNullOrBlank()) {
            "Aurelis versionName must be configured"
        }

        val nativeBuild = file("src/main/cpp/CMakeLists.txt").readText()
        listOf("analysis", "loopmix", "dsd", "dst", "exclusive", "usb").forEach { name ->
            check(nativeBuild.contains("add_library(aurelis_$name SHARED")) {
                "Missing native library libaurelis_$name.so"
            }
        }
        val exports = file("src/main/cpp/bitperfect/exports.map").readText()
        check(exports.contains("Java_com_music_aurelis_playback_audio_bitperfect_*")) {
            "Native exported JNI symbols do not match com.music.aurelis"
        }
        logger.lifecycle("Aurelis build identity: com.music.aurelis (prod), com.dev.aurelis (dev); native targets verified")
    }
}
