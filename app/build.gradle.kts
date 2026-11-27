import java.util.Base64

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    // 도메인 기반 패키지 이름(hananakick.cc → com.hananakick.airoid): 스토어 요구사항. 네임스페이스와 applicationId를 항상 같게 둔다 —
    // manifests의 상대 컴포넌트 이름(.MainActivity)과 JNI Java_com_hananakick_airoid_* 심볼이 이 패키지를 전제로 한다.
    namespace = "com.hananakick.airoid"
    compileSdk = 36
    // 로컬(Homebrew NDK)이 있으면 그걸 쓰고, 없으면(CI 등) AGP가 ndkVersion을 다운로드한다
    ndkVersion = "29.0.14206865"
    if (file("/opt/homebrew/share/android-ndk").exists()) {
        ndkPath = "/opt/homebrew/share/android-ndk"
    }

    defaultConfig {
        applicationId = "com.hananakick.airoid"
        minSdk = 26
        targetSdk = 36
        // 버전 스키마: versionCode = major*10000 + minor*100 + patch (1.0.0 → 10000, 1.0.1 → 10001, 1.1.0 → 10100)
        versionCode = 10000
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        externalNativeBuild {
            cmake {
                arguments += "-DANDROID_STL=c++_shared"
                arguments += "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    // 릴리즈 서명: 로컬은 키스토어 파일(AIROID_KEYSTORE*), CI는 시크릿(KEYSTORE_BASE64)로 넘긴다.
    // 둘 다 없으면 서명 설정 자체를 만들지 않아 unsigned로 남는다.
    signingConfigs {
        val localStore = System.getenv("AIROID_KEYSTORE")
        val encodedStore = System.getenv("KEYSTORE_BASE64")
        val store: File? = when {
            !localStore.isNullOrEmpty() -> file(localStore)
            !encodedStore.isNullOrEmpty() -> File.createTempFile("airoid-keystore", ".jks")
                .also { it.writeBytes(Base64.getDecoder().decode(encodedStore)) }
            else -> null
        }
        if (store != null) {
            create("release") {
                val storePw = System.getenv("AIROID_KEYSTORE_PASSWORD") ?: System.getenv("KEYSTORE_PASSWORD")
                storeFile = store
                storePassword = storePw
                keyAlias = System.getenv("AIROID_KEY_ALIAS") ?: System.getenv("KEY_ALIAS")
                    ?: error("AIROID_KEY_ALIAS(또는 KEY_ALIAS)가 필요합니다")
                keyPassword = System.getenv("AIROID_KEY_PASSWORD") ?: System.getenv("KEY_PASSWORD") ?: storePw
            }
        }
    }

    buildTypes {
        debug {
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        prefab = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.kotlinx.coroutines)
    implementation(libs.oboe)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.ui.tooling.preview)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
