plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.zamir.bybitaitrader"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.zamir.bybitaitrader"
        minSdk = 26
        targetSdk = 35
        versionCode = 12
        versionName = "0.9.3"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
}
