plugins {
    kotlin("jvm") version "2.2.21"
    application
}

repositories {
    maven("https://maven-central.storage-download.googleapis.com/maven2")
    mavenCentral()
}

dependencies {
    implementation("com.microsoft.onnxruntime:onnxruntime:1.20.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("com.github.wendykierp:JTransforms:3.1")
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")
    implementation("com.github.luben:zstd-jni:1.5.6-9")
    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.4")
}

kotlin {
    jvmToolchain(21)
    sourceSets.main { kotlin.srcDir(layout.buildDirectory.dir("approved")) }
}

val stageApprovedLearning by tasks.registering(Copy::class) {
    from("../app/src/main/java/com/music/aurelis/intelligence/NeuralPreferenceModel.kt")
    into(layout.buildDirectory.dir("approved"))
}
tasks.named("compileKotlin") { dependsOn(stageApprovedLearning) }
tasks.test { useJUnitPlatform() }
application { mainClass.set("com.music.aurelis.fusion.MainKt") }

distributions.main {
    contents {
        from("../LICENSE")
        from("RELEASE.md")
    }
}
