plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    `maven-publish`
}

android {
    namespace  = "run.toprak.rakam"
    compileSdk = 34
    ndkVersion = "26.1.10909125"

    defaultConfig {
        minSdk = 21

        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DANDROID_STL=none",
                    "-DANDROID_TOOLCHAIN=clang",
                )
                cFlags += listOf("-O3", "-fvisibility=hidden", "-ffunction-sections")
            }
        }

        ndk {
            // 64-bit only. armeabi-v7a is off because rakam's NEON path
            // uses AArch64-specific intrinsics (vaddv_u8 etc.); bringing
            // 32-bit ARM back means gating those with #ifdefs, which we
            // can do later if demand surfaces.
            abiFilters += listOf("arm64-v8a", "x86_64")
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    externalNativeBuild {
        cmake {
            path    = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            consumerProguardFiles("consumer-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    sourceSets {
        named("main") {
            kotlin.srcDirs("src/main/kotlin")
        }
        named("androidTest") {
            kotlin.srcDirs("src/androidTest/kotlin")
        }
    }

    // Publishable release variant.
    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

dependencies {
    implementation(libs.androidx.core)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.junit)
}

afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                groupId    = "run.toprak"
                artifactId = "rakam"
                version    = "0.1.0"
                from(components["release"])

                pom {
                    name.set("rakam")
                    description.set(
                        "Regex-free, heap-free, SIMD phone-number parser — " +
                        "Android (Kotlin) wrapper over the C core."
                    )
                    url.set("https://github.com/toprakdeviren/rakam-android")
                    licenses {
                        license {
                            name.set("MIT License")
                            url.set("https://opensource.org/licenses/MIT")
                        }
                    }
                }
            }
        }
    }
}
