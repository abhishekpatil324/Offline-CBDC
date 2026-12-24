plugins {
    id("com.android.application") version "8.10.1"
    id("org.jetbrains.kotlin.android") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
}
android {
    namespace = "dev.offlinecbdc.checkout"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.offlinecbdc.checkout"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
// Checkout's published POM requests LATEST. Pin the tested transitive versions.
configurations.configureEach {
    resolutionStrategy.force("com.razorpay:standard-core:1.7.23", "com.razorpay:core:1.0.23")
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("com.razorpay:checkout:1.6.41")
    testImplementation("junit:junit:4.13.2")
}
