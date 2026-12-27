plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kover)
}

kotlin {
    jvmToolchain(21)
    jvm()
    iosArm64()
    iosSimulatorArm64()
    sourceSets {
        commonMain.dependencies {
            api(libs.okio)
            api(libs.coroutines.core)
            implementation(libs.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
            implementation(libs.okio.fake)
        }
    }
}

val pitest by configurations.creating

dependencies {
    pitest(libs.pitest)
}

tasks.register<JavaExec>("mutationTest") {
    description = "テストが実装の誤りを見つけられるかを、実装を書き換えて確かめる"
    group = "verification"
    dependsOn("jvmTestClasses")
    val classes = layout.buildDirectory.dir("classes/kotlin/jvm")
    classpath = pitest + files(classes.map { it.dir("main") }, classes.map { it.dir("test") }) +
        configurations["jvmTestRuntimeClasspath"]
    mainClass = "org.pitest.mutationtest.commandline.MutationCoverageReport"
    args(
        "--reportDir", layout.buildDirectory.dir("reports/pitest").get().asFile.path,
        "--targetClasses", "work.okamyuji.koenote.core.*",
        "--targetTests", "work.okamyuji.koenote.core.*Test",
        "--sourceDirs", file("src/commonMain/kotlin").path,
        "--outputFormats", "XML,HTML",
        "--threads", "6",
        "--timestampedReports", "false",
    )
}
