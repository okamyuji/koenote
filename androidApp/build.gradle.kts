plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val prepareModels by tasks.registering(Exec::class) {
    description = "同梱するモデルをそろえる。別のモデルは -Pkoenote.model=フォルダー名 で選ぶ"
    workingDir = rootDir
    commandLine("scripts/prepare-models.sh", providers.gradleProperty("koenote.model").getOrElse("kanaria"))
}

android {
    namespace = "work.okamyuji.koenote"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    ndkVersion = "28.2.13676358"
    defaultConfig {
        applicationId = "work.okamyuji.koenote"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild { cmake { arguments += "-DANDROID_STL=c++_shared" } }
        testInstrumentationRunner = "work.okamyuji.koenote.TestRunner"
    }
    // 端末テストは録音をすべて消すので、普段使うアプリと保存場所を分ける
    testBuildType = "deviceTest"
    buildTypes {
        create("deviceTest") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".devicetest"
            matchingFallbacks += "debug"
        }
    }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    buildFeatures { compose = true }
    // 起動のたびに数百MBを展開しないよう、モデルは圧縮せずに入れる
    androidResources { noCompress += listOf("onnx", "txt") }
    sourceSets.named("main") {
        assets.directories += rootDir.resolve("build/bundle").path
        jniLibs.directories += rootDir.resolve("native/out/android").path
    }
    sourceSets.named("androidTest") { assets.directories += rootDir.resolve("native/deps/audio").path }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

tasks.named("preBuild") { dependsOn(prepareModels) }

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.biometric)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.uiautomator)
}
