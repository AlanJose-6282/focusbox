plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

android {
    namespace = "com.reelcounter"
    compileSdk = 37
    buildToolsVersion = "36.0.0"
    defaultConfig { applicationId = "com.reelcounter"; minSdk = 26; targetSdk = 35; versionCode = 1; versionName = "1.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
