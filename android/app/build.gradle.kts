plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "vn.gapdoi.auto"
    compileSdk = 34
    defaultConfig {
        applicationId = "vn.gapdoi.auto"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }
    buildTypes {
        release {
            // R8 thu gọn code (ML Kit kéo theo nhiều thư viện); lớp khai báo trong manifest được giữ tự động
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Ký bằng khoá debug để cài thẳng (sideload) được; không dùng để lên Play Store.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    // Nhận dạng chữ ngay trên máy (mô hình Latin đóng gói trong APK, không cần mạng hay Google Play Services)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    testImplementation("junit:junit:4.13.2")
}
