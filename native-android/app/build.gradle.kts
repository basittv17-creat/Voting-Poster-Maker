import java.util.Properties

plugins {
    id("com.android.application") version "8.13.2"
    id("org.jetbrains.kotlin.android") version "2.2.21"
}

val signingFile = providers.environmentVariable("VPM_RELEASE_SIGNING_FILE").orNull?.let(rootProject::file)
val signingProperties = signingFile?.let { file ->
    Properties().apply { file.inputStream().use(::load) }
}

android {
    namespace = "com.awisogera.votingpostermaker"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "com.awisogera.votingpostermaker"
        minSdk = 24
        targetSdk = 36
        // Fixed release version; increment manually only for an approved Play release.
        versionCode = 14
        versionName = "10.4"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    if (signingProperties != null && signingFile != null) {
        fun signingValue(name: String) = signingProperties.getProperty(name)?.takeIf(String::isNotBlank)
            ?: error("Missing release signing property: $name")
        val production = signingConfigs.create("production") {
            storeFile = signingFile.parentFile.resolve(signingValue("storeFile"))
            storePassword = signingValue("storePassword")
            keyAlias = signingValue("keyAlias")
            keyPassword = signingValue("keyPassword")
        }
        buildTypes.named("release") { signingConfig = production }
    }
    buildTypes.named("release") {
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(
            getDefaultProguardFile("proguard-android-optimize.txt"),
            "proguard-rules.pro",
        )
    }
    bundle {
        // The in-app selector must have all three translations on every device.
        language { enableSplit = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation("com.google.android.play:app-update:2.1.0")
    implementation("androidx.core:core:1.16.0")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
