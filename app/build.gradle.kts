import java.security.KeyStore
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release test updates must match the signing certificate of the distributed 0.2.3 APK.
val updateKeystore = if (providers.gradleProperty("updateBuild").orNull == "true") {
    val path = providers.environmentVariable("SPRACHASSISTENT_DEBUG_KEYSTORE").orNull
        ?: error("Für ein APK-Update muss SPRACHASSISTENT_DEBUG_KEYSTORE auf den bisherigen Keystore zeigen.")
    val keystore = file(path)
    check(keystore.isFile) { "Der angegebene Update-Keystore fehlt." }

    val store = KeyStore.getInstance(keystore, "android".toCharArray())
    val alias = "androiddebugkey"
    check(store.isKeyEntry(alias)) { "Im Update-Keystore fehlt der private Schlüssel für $alias." }
    val certificate = checkNotNull(store.getCertificate(alias))
    val digest = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
        .joinToString("") { "%02x".format(it) }
    check(digest == "f4645c694911aa9e9d22e7f39093d77ac6c748ff6a3d5c9d6d50570be8da7991") {
        "Der Keystore passt nicht zur verteilten 0.2.3-APK. Das Update wurde nicht gebaut."
    }
    keystore
} else null

android {
    namespace = "de.kriz.sprachassistent"
    compileSdk = 36

    defaultConfig {
        applicationId = "de.kriz.sprachassistent"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "0.2.4"
    }

    if (updateKeystore != null) {
        val existingSigner = signingConfigs.getByName("debug").apply { storeFile = updateKeystore }
        buildTypes.getByName("release").signingConfig = existingSigner
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation(platform("androidx.compose:compose-bom:2026.05.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.18.0")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
