plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 릴리스 서명: 공용 서명키가 준비되면 SIGNING_KEY_FILE/SIGNING_STORE_PASS/SIGNING_ALIAS/
// SIGNING_KEY_PASS 환경변수로 넘겨 서명합니다. 키가 없으면 release 산출물은 서명 없이 나옵니다
// (디버그 키로 대신 서명해 배포 사고가 나지 않도록 일부러 비워 둡니다).
val signingKeyFile: File? = System.getenv("SIGNING_KEY_FILE")
    ?.let { File(it) }
    ?.takeIf { it.isFile }
val hasSigningKey = signingKeyFile != null

android {
    namespace = "com.jini.meeting"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.jini.meeting"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "1.0.1"

        // 업데이트 확인에 쓰는 저장소 (설정 화면 → 최신 버전 확인)
        buildConfigField("String", "GITHUB_OWNER", "\"ryujini\"")
        buildConfigField("String", "GITHUB_REPO", "\"jini-meeting\"")

        // 회의용이라 휴대폰 CPU(arm)만 넣어 APK 를 가볍게 유지합니다.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (hasSigningKey) {
            create("release") {
                storeFile = signingKeyFile
                storePassword = System.getenv("SIGNING_STORE_PASS")
                keyAlias = System.getenv("SIGNING_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASS")
                storeType = if (signingKeyFile!!.name.endsWith(".jks")) "JKS" else "PKCS12"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasSigningKey) signingConfigs.getByName("release") else null
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { test ->
                test.maxHeapSize = "2048m"
                // 회사/빌드 서버처럼 사용자 폴더가 없는 환경에서는 Robolectric 이 안드로이드 런타임
                // jar 를 내려받을 곳을 못 찾습니다. 그럴 때는 미리 받아 둔 폴더를 알려 주면 됩니다.
                val depsDir = System.getenv("ROBOLECTRIC_DEPS_DIR")
                if (!depsDir.isNullOrBlank()) {
                    test.systemProperty("robolectric.offline", "true")
                    test.systemProperty("robolectric.dependency.dir", depsDir)
                }
            }
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // 폰 안에서 끝나는 음성 인식 + 화자 구분 (sherpa-onnx: SenseVoiceSmall + Silero VAD + 3D-Speaker)
    // AAR 을 app/libs 에 넣어 두어 CI/로컬 빌드에 별도 내려받기 단계가 필요 없습니다.
    implementation(files("libs/sherpa-onnx-1.13.8.aar"))

    // 폰 안에서 끝나는 번역 (Google ML Kit On-Device Translation)
    implementation("com.google.mlkit:translate:17.0.3")

    // Firebase/ML Kit Task 를 코루틴에서 기다리기 위해 필요
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    testImplementation("org.robolectric:robolectric:4.11.1")
    testImplementation("androidx.test:core:1.5.0")
    testImplementation(platform("androidx.compose:compose-bom:2024.06.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
