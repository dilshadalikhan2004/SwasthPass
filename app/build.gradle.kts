// Copyright 2024-2026 Nexa AI, Inc.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    id("org.jetbrains.kotlin.plugin.serialization") version "1.9.23"
}

android {
    namespace = "com.nexa.demo"
    compileSdk = 36

    val releaseKeystoreFile = file("${rootProject.projectDir}/swasthpass-release.jks")
    signingConfigs {
        if (releaseKeystoreFile.exists()) {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = project.findProperty("KEYSTORE_PASSWORD")?.toString() ?: ""
                keyAlias = "swasthpass"
                keyPassword = project.findProperty("KEY_PASSWORD")?.toString() ?: ""
            }
        }
    }

    defaultConfig {
        applicationId = "com.swasthpass.app"
        minSdk = 27
        targetSdk = 36
        versionCode = 9
        versionName = "1.4.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            // R8 enabled to generate mapping.txt (deobfuscation file for Play Console).
            // -dontobfuscate in proguard-rules.pro ensures no renaming happens,
            // so the app behaviour is identical to isMinifyEnabled=false.
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfigs.findByName("release")?.let { signingConfig = it }
            // Request symbol table from any project-compiled .so files (best-effort;
            // Nexa SDK native libs are stripped by the SDK itself).
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
        }

        debug {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
//    sourceSets {
//        getByName("main") {
//            jniLibs.srcDirs("src/main/jniLibs")
//        }
//    }
    packaging {
        jniLibs {
            // Extract native libs to nativeLibraryDir so NexaSdk.init() can
            // locate and register libnexa_plugin_*.so via filesystem paths.
            useLegacyPackaging = true
            // libstable-diffusion is part of the Nexa SDK AAR but is not used in this app.
            excludes += "**/libstable-diffusion.so"
            // HTP profiling/tracing readers are only needed for SDK development benchmarks.
            excludes += "**/libQnnHtpOptraceProfilingReader.so"
            excludes += "**/libQnnChrometraceProfilingReader.so"
            excludes += "**/libQnnHtpProfilingReader.so"
            excludes += "**/libQnnJsonProfilingReader.so"
            excludes += "**/libQnnLpaiProfilingReader.so"
            // Every libQnn*.so in lib/arm64-v8a is duplicated in assets/npu/htp-files{,-v81}/.
            // The Nexa SDK loads QNN libs from the assets copies instead of System.loadLibrary.
            excludes += "**/libQnn*.so"
            // libdeepseek-ocr.so has 4 KB ELF alignment (align=0x1000) — fails Play 16 KB check.
            // We don't use DeepSeek OCR (we use PaddleOCR); safe to exclude.
            excludes += "**/libdeepseek-ocr.so"
        }
    }

    androidResources {
        // Keep asset .so files uncompressed so their 16 KB ELF alignment is preserved
        // when Play extracts them. Applies to assets/npu/... QNN runtime libs.
        noCompress += "so"
    }

    buildFeatures {
        viewBinding = true
        dataBinding = true
        compose = true
        buildConfig = true
    }
}

val bridgePathExist = gradle.extra["bridgePathExist"] as Boolean
print("bridgePathExist: $bridgePathExist\n")

// Keep all Qualcomm Hexagon HTP runtimes (v79/v81/v85) so Snapdragon 8 Elite (OnePlus 13s / sm8750)
// and newer Snapdragon flagship devices (e.g., iQOO 16) can use NPU acceleration without missing HTP libs.
afterEvaluate {
    for (variantName in listOf("Release", "Debug")) {
        tasks.findByName("merge${variantName}Assets")?.doLast {
            outputs.files.forEach { dir ->
                // Strip profiling/tracing reader libs from all HTP asset folders (~6 MB compressed)
                val profilingPatterns = listOf(
                    "libQnnHtpOptraceProfilingReader.so",
                    "libQnnChrometraceProfilingReader.so",
                    "libQnnHtpProfilingReader.so",
                    "libQnnJsonProfilingReader.so",
                    "libQnnLpaiProfilingReader.so"
                )
                for (htpDir in listOf("npu/htp-files", "npu/htp-files-v81", "npu/htp-files-v85")) {
                    for (lib in profilingPatterns) {
                        File(dir, "$htpDir/$lib").takeIf { it.exists() }?.delete()
                    }
                }
            }
        }
    }
}

dependencies {

    // ===== NEXA CLOUD SDK =====
    // Pinned to 0.0.24 (latest stable per docs.nexa.ai/en/nexa-sdk-android/quickstart)
    implementation("ai.nexa:core:0.0.24")
    // ===== NEXA CLOUD SDK END =====

    // ===== GOOGLE AI EDGE — LiteRT-LM (Gemma 4) =====
    // LiteRT-LM is Google's production-ready on-device LLM inference framework.
    // Used to run Gemma 4 E2B (litert-community/gemma-4-E2B-it-litert-lm) on-device.
    // For Gemma 4 Good Hackathon submission.
    implementation(libs.litert.lm.android)
    // ===== GOOGLE AI EDGE END =====
    implementation(project(":transform"))
    implementation(":okdownload-core@aar")
    implementation(":okdownload-sqlite@aar")
    implementation(":okdownload-okhttp@aar")
    implementation(":okdownload-ktx@aar")
    implementation(kotlin("reflect"))
    implementation(libs.glide)
    implementation(libs.gson)
    implementation(libs.markwon.core)
    implementation(libs.markwon.strikethrough)
    implementation(libs.markwon.tables)
    implementation(libs.markwon.linkify)
    implementation(libs.recyclerview)
    implementation(libs.toaster)
    implementation(libs.material)
    implementation(libs.imm.bar)
    implementation(libs.imm.bar.ktx)
    implementation(libs.auto.size)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.constraintlayout)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}