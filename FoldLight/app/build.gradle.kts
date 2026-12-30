plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "dev.gom.foldlight"
    compileSdk = 35
    buildFeatures { aidl = true }
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "dev.gom.foldlight.edge"
        minSdk = 30
        targetSdk = 35
        versionCode = 33
        versionName = "6.3.6"
    }
    buildTypes { getByName("debug") { isDebuggable=false } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    testImplementation("junit:junit:4.13.2")
}
