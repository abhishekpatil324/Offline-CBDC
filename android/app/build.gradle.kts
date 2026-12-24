import java.security.cert.CertificateFactory
import java.util.Base64

plugins {
    id("com.android.application") version "8.10.1"
    id("org.jetbrains.kotlin.android") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
}
// Re-encode a public X.509 certificate only. A checkout without a lab certificate can still build offline.
val labCertificate = rootProject.file("../.tools/phone-tls.der")
val labCertificateBase64 = if(labCertificate.isFile) labCertificate.inputStream().use { input ->
    val cert = CertificateFactory.getInstance("X.509").generateCertificate(input)
    Base64.getEncoder().encodeToString(cert.encoded)
} else ""
android {
    namespace = "dev.offlinecbdc.relay"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.offlinecbdc.relay"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "dev.offlinecbdc.relay.VirtualRun"
        buildConfigField("String","PHONE_TLS_CERT","\"$labCertificateBase64\"")
        javaCompileOptions.annotationProcessorOptions.arguments["room.schemaLocation"] = "$projectDir/schemas"
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions.unitTests.all {
        it.systemProperty("relay.peerLab", providers.gradleProperty("peerLab").orElse("false").get())
    }
    sourceSets["main"].java.srcDir("../../backend/src/main/java/dev/offlinecbdc/protocol")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation("androidx.room:room-runtime:2.7.2")
    annotationProcessor("androidx.room:room-compiler:2.7.2")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
