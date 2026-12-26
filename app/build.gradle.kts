import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

fun escapeBuildConfigString(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"")

fun resolveSetting(key: String): String =
    (System.getenv(key) ?: localProps.getProperty(key, "")).trim()

val spotifyClientId = localProps.getProperty("SPOTIFY_CLIENT_ID", "").trim()
val spotifyRedirectUri = localProps.getProperty("SPOTIFY_REDIRECT_URI", "http://127.0.0.1:43219/callback")
    .trim()
    .ifEmpty { "http://127.0.0.1:43219/callback" }

val releaseStoreFilePath = resolveSetting("RELEASE_STORE_FILE")
val releaseStorePassword = resolveSetting("RELEASE_STORE_PASSWORD")
val releaseKeyAlias = resolveSetting("RELEASE_KEY_ALIAS")
val releaseKeyPassword = resolveSetting("RELEASE_KEY_PASSWORD")
val hasReleaseSigning = listOf(
    releaseStoreFilePath,
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword
).all { it.isNotEmpty() }

android {
    namespace = "com.giutaca123.syncmusic"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.giutaca123.syncmusic"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "1.1.0"

        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"${escapeBuildConfigString(spotifyClientId)}\"")
        buildConfigField("String", "SPOTIFY_REDIRECT_URI", "\"${escapeBuildConfigString(spotifyRedirectUri)}\"")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFilePath)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkReleaseBuilds = false
        disable += setOf(
            "GradleDependency",
            "AndroidGradlePluginVersion",
            "NewerVersionAvailable"
        )
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.browser)
    implementation(libs.play.services.auth)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
