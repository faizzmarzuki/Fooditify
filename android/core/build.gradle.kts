plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}
android {
    namespace = "my.foodify.core"
    compileSdk = 37
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    defaultConfig { minSdk = 26 }
    buildFeatures { compose = true }
}
dependencies {
    api(platform("androidx.compose:compose-bom:2025.04.01"))
    api("androidx.compose.material3:material3:1.5.0")
    api("androidx.activity:activity-compose:1.10.1")
    api("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    api("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    // Draws OpenStreetMap streets in our own style. OpenGL runs on more phones than the Vulkan build.
    implementation("org.maplibre.gl:android-sdk-opengl:13.8.1")
}
