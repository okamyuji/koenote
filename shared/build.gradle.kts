import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
}

// アプリではXcodeがビルドするC++層を、シミュレータのテスト用にもビルドする
val engineObject = layout.buildDirectory.file("native/kn_engine.o").get().asFile
val compileEngineForTest by tasks.registering(Exec::class) {
    val source = rootDir.resolve("native/kn_engine.cpp")
    inputs.files(source, rootDir.resolve("native/kn_engine.h"))
    outputs.file(engineObject)
    commandLine(
        "xcrun", "-sdk", "iphonesimulator", "clang++", "-std=c++17", "-O2",
        "-target", "arm64-apple-ios17.0-simulator", "-I", rootDir.resolve("native/out/include").path,
        "-isystem", rootDir.resolve("native/out/include/onnxruntime").path,
        "-c", source.path, "-o", engineObject.path,
    )
}

kotlin {
    jvmToolchain(21)
    android {
        namespace = "work.okamyuji.koenote.shared"
        compileSdk {
            version = release(37) { minorApiLevel = 1 }
        }
        minSdk = 29
    }
    // 画面のテストを端末なしで動かすためのターゲット
    jvm()
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.compilations.getByName("main").cinterops.create("kn") {
            definitionFile = file("src/nativeInterop/cinterop/kn.def")
            includeDirs(rootDir.resolve("native"))
        }
        target.binaries.framework {
            baseName = "Shared"
            isStatic = true
            binaryOption("bundleId", "work.okamyuji.koenote.shared")
        }
    }
    iosSimulatorArm64().binaries.getTest("DEBUG").apply {
        linkTaskProvider.configure { dependsOn(compileEngineForTest) }
        linkerOpts(
            engineObject.path, "-L${rootDir.resolve("native/out/ios-sim")}", "-lsherpa-onnx", "-lonnxruntime",
            "-lc++", "-framework", "CoreML", "-framework", "LocalAuthentication",
        )
    }
    sourceSets {
        iosTest.dependencies { implementation(kotlin("test")) }
        commonMain.dependencies {
            api(project(":core"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.navigationevent)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(compose.desktop.currentOs)
            implementation(libs.compose.ui.test)
            implementation(libs.okio.fake)
            implementation(libs.coroutines.test)
        }
    }
}

tasks.withType<KotlinNativeSimulatorTest>().configureEach {
    environment("SIMCTL_CHILD_KOENOTE_ROOT", rootDir.path)
}
