import java.util.Properties

plugins {
    id("com.android.application") version "8.13.2"
    id("org.jetbrains.kotlin.android") version "2.2.21"
}

val signingFile = providers.environmentVariable("VPM_RELEASE_SIGNING_FILE").orNull?.let(rootProject::file)
val signingProperties = signingFile?.let { file ->
    Properties().apply { file.inputStream().use(::load) }
}

val referralApiBaseUrl = providers.gradleProperty("referralApiBaseUrl").orNull
    ?.trim()
    ?.takeIf(String::isNotBlank)
    ?: "https://voting-poster-referrals.votingpostermaker.workers.dev"

require(referralApiBaseUrl.startsWith("https://")) {
    "Referral API must use HTTPS"
}

android {
    namespace = "com.awisogera.votingpostermaker"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "com.awisogera.votingpostermaker"
        minSdk = 24
        targetSdk = 36
        // All distribution flavors share one install identity and coordinated version.
        // Increment this shared versionCode for every cross-store release; never reset it per flavor.
        versionCode = 15
        versionName = "10.5"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "REFERRAL_API_BASE_URL", "\"$referralApiBaseUrl\"")
        buildConfigField(
            "String",
            "GALAXY_STORE_APP_URL",
            "\"${providers.gradleProperty("galaxyStoreAppUrl").orElse("").get()}\"",
        )
    }

    buildFeatures {
        buildConfig = true
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("play") {
            dimension = "distribution"
            buildConfigField("String", "DISTRIBUTION_STORE", "\"play\"")
        }
        create("samsung") {
            dimension = "distribution"
            // Intentionally no applicationIdSuffix: Samsung and Play are the same app.
            buildConfigField("String", "DISTRIBUTION_STORE", "\"samsung\"")
        }
        create("web") {
            dimension = "distribution"
            buildConfigField("String", "DISTRIBUTION_STORE", "\"web\"")
        }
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
    implementation("com.google.android.gms:play-services-ads:25.5.0")
    implementation("com.google.android.ump:user-messaging-platform:4.0.0")
    implementation("androidx.core:core:1.16.0")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")

    // Samsung publishes the Install Referrer Library behind Samsung Developer
    // sign-in. Add its official AAR/JAR under app/libs when it is available.
    listOf("libs/samsung-install-referrer.aar", "libs/samsung-install-referrer.jar")
        .map(::file)
        .filter { it.isFile }
        .forEach { add("samsungImplementation", files(it)) }
}
