plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
val runNo = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
android {
    namespace = "kr.chosh.inspect"
    compileSdk = 34
    defaultConfig {
        applicationId = "kr.chosh.inspect"
        minSdk = 24
        targetSdk = 34
        versionCode = runNo
        versionName = "1.$runNo"
    }
    signingConfigs {
        create("rel") {
            storeFile = file("inspect.jks")
            storePassword = "inspect2026"
            keyAlias = "inspect"
            keyPassword = "inspect2026"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("rel")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.activity:activity-ktx:1.9.2")
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0-beta1")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
}
