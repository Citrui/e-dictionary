plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.dayword.app"
    compileSdk = 35

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        applicationId = "com.dayword.app"
        if (providers.gradleProperty("parallelInstall").orNull == "true") {
            applicationIdSuffix = ".offline"
            resValue("string", "app_name", "E-Dit")
        } else {
            resValue("string", "app_name", "E-Dit")
        }
        minSdk = 26
        targetSdk = 35
        versionCode = 23
        versionName = "0.3.19"
    }

    val stableKeystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
    val stableSigningPassword = System.getenv("ANDROID_SIGNING_PASSWORD")
    if (System.getenv("CI") == "true") {
        require(!stableKeystorePath.isNullOrBlank() && !stableSigningPassword.isNullOrBlank()) {
            "CI must use the persistent signing key; refusing a random debug signature."
        }
    }
    if (!stableKeystorePath.isNullOrBlank() && !stableSigningPassword.isNullOrBlank()) {
        signingConfigs {
            create("stable") {
                storeFile = file(stableKeystorePath)
                storeType = "pkcs12"
                storePassword = stableSigningPassword
                keyAlias = "dayword"
                keyPassword = stableSigningPassword
            }
        }
        buildTypes.getByName("debug") {
            signingConfig = signingConfigs.getByName("stable")
        }
    }

    buildFeatures { compose = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.testLogging { events("passed", "failed", "skipped") } }
    }
}

dependencies {
    implementation("androidx.documentfile:documentfile:1.0.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    implementation(project(":dictionary-core"))
    implementation("org.jsoup:jsoup:1.18.3")
    val composeBom = platform("androidx.compose:compose-bom:2025.03.00")
    implementation(composeBom)
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.room:room-runtime:2.7.1")
    implementation("androidx.room:room-ktx:2.7.1")
    ksp("androidx.room:room-compiler:2.7.1")

    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
}
