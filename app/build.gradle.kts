import java.security.KeyStore
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val migrationBuild = providers.gradleProperty("migrationBuild").orNull == "true"
val releasePassword = providers.environmentVariable("SPRACHASSISTENT_RELEASE_PASSWORD").orNull
val releaseKeystore = providers.environmentVariable("SPRACHASSISTENT_RELEASE_KEYSTORE").orNull?.let { path ->
    val keystore = file(path)
    check(keystore.isFile) { "Der angegebene Release-Keystore fehlt." }

    val password = checkNotNull(releasePassword) { "SPRACHASSISTENT_RELEASE_PASSWORD fehlt." }
    val store = KeyStore.getInstance(keystore, password.toCharArray())
    check(store.isKeyEntry("sprachassistent")) { "Der private Release-Schlüssel fehlt." }
    val certificate = checkNotNull(store.getCertificate("sprachassistent"))
    val digest = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
        .joinToString("") { "%02x".format(it) }
    check(digest == "7ca636bd460e73584b8802465d0659cc0e9852aa9d6c65f4bbe18839a3b1bc09") {
        "Der Keystore passt nicht zur dauerhaften Release-Signatur."
    }
    keystore
}

android {
    namespace = "de.kriz.sprachassistent"
    compileSdk = 36

    defaultConfig {
        applicationId = "de.kriz.sprachassistent.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 13
        versionName = "0.3.1"
        manifestPlaceholders["assistantLabel"] = "Sprachassistent"
    }

    buildTypes.getByName("debug") {
        if (!migrationBuild) {
            applicationIdSuffix = ".debug"
            manifestPlaceholders["assistantLabel"] = "Sprachassistent Debug"
        }
    }

    if (releaseKeystore != null) {
        val releaseSigner = signingConfigs.create("stableRelease") {
            storeFile = releaseKeystore
            storeType = "PKCS12"
            storePassword = releasePassword
            keyAlias = "sprachassistent"
            keyPassword = releasePassword
        }
        buildTypes.getByName("release").signingConfig = releaseSigner
        if (migrationBuild) buildTypes.getByName("debug").signingConfig = releaseSigner
    } else {
        check(!migrationBuild) { "Der Migrationsbuild benötigt den Release-Keystore." }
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
