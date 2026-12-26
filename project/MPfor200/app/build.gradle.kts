plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.mpfor200"
    compileSdk {
        version = release(37)
    }
    defaultConfig {
        // 默认包名。可用 -PappId=xxx 覆盖：
        //   本机 motorola edge 70 把「副摄」和「50MP 满分辨率」都锁在厂商白名单里
        //   （vendor.camera.aux.packagelist / ro.camera.cfa.packagelist），
        //   而 com.motorola.camera3 在设备上并未安装、却同时在这两个白名单中，
        //   因此可用 -PappId=com.motorola.camera3 做一个"借壳"验证版本。
        //   注意：namespace 不变，Kotlin 里的全限定类名不受影响。
        applicationId = (project.findProperty("appId") as String?) ?: "com.example.mpfor200"
        minSdk = 28
        targetSdk = 36
        versionCode = 14
        versionName = "2.3.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // 后端地址不再硬编码在 ApiService.kt 里。
        // 可在 gradle.properties 中覆盖：apiBaseUrl=http://192.168.1.10:8000/
        // 10.0.2.2 是 Android 模拟器访问宿主机 localhost 的固定地址。
        buildConfigField(
            "String",
            "API_BASE_URL",
            "\"${project.findProperty("apiBaseUrl") ?: "http://10.0.2.2:8000/"}\""
        )
        // 图片绝对地址前缀；留空则用 API_BASE_URL 拼接
        buildConfigField(
            "String",
            "IMAGE_BASE_URL",
            "\"${project.findProperty("imageBaseUrl") ?: ""}\""
        )
    }

    testOptions {
        // android.util.Log 等方法在 JVM 单测里没有实现，返回默认值即可，
        // 否则调度器打一行日志就会把测试打挂
        unitTests.isReturnDefaultValues = true
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            buildConfigField("boolean", "VERBOSE_LOG", "true")
        }
        release {
            optimization {
                enable = false
            }
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            buildConfigField("boolean", "VERBOSE_LOG", "false")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources.noCompress += "onnx"
    // Kotlin 仅链接 JNI 与 ONNX Runtime，去掉独立 C/C++ 接口，保留所有处理器架构。
    packaging.jniLibs.excludes += setOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so")
}

dependencies {
    // 手机端流式中文识别。模型及许可证位于 src/main/assets/speech-zh。
    implementation(files("libs/sherpa-onnx-1.12.20.aar"))
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.bom)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.camera:camera-core:1.5.3")
    implementation("androidx.camera:camera-camera2:1.5.3")
    implementation("androidx.camera:camera-lifecycle:1.5.3")
    implementation("androidx.camera:camera-video:1.5.3")
    implementation("androidx.camera:camera-view:1.5.3")
    implementation("androidx.camera:camera-extensions:1.5.3")
    implementation("com.google.mlkit:pose-detection:18.0.0-beta5")
    implementation("com.google.mlkit:segmentation-selfie:16.0.0-beta6")
    // 取景识别随包分发。文档扫描界面由 Google Play 服务按需安装。
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    implementation("com.google.mlkit:image-labeling:17.0.9")
    implementation("com.google.mlkit:face-detection:16.1.7")
    // beta3 与现有姿态及自拍分割共用 mediapipe-internal beta10。
    implementation("com.google.mlkit:face-mesh-detection:16.0.0-beta3")
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.retrofit2:converter-moshi:2.9.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")
    implementation("com.squareup.moshi:moshi-kotlin:1.15.0")
    implementation("androidx.compose.ui:ui-graphics")
    implementation(project(":core"))

    // ========== 高德 V10/V11 三合一（地图 + 定位 + 搜索）==========
    // 已锁定精确版本号，确保跨环境构建可复现且不触发 Gradle 配置缓存过期。
    implementation("com.amap.api:3dmap-location-search:11.3.100_loc11.3.101_sea9.8.1")
}
