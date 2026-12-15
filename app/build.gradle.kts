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
        versionCode = 30
        versionName = "0.10.12"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    testImplementation("junit:junit:4.13.2")
    // Use a real JSON implementation in local JVM tests; Android stubs return defaults.
    testImplementation("org.json:json:20240303")
}
