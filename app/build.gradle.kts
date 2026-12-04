import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Version comes from the release tag (v1.2.0 -> 1.2.0); locally from gradle.properties.
// versionCode = MAJOR*1_000_000 + MINOR*10_000 + PATCH*100 + (beta number, or 99 for final)
val appVersion: String = (project.findProperty("plugo.version") as String?)?.removePrefix("v") ?: "1.0.0"

fun versionCodeOf(name: String): Int {
    val core = name.substringBefore('-')
    val parts = core.split('.').map { it.toIntOrNull() ?: 0 } + listOf(0, 0, 0)
    val pre = name.substringAfter('-', "")
    val preNumber = if (pre.isEmpty()) 99 else (Regex("""(\d+)""").find(pre)?.value?.toIntOrNull() ?: 1).coerceIn(1, 98)
    return parts[0] * 1_000_000 + parts[1] * 10_000 + parts[2] * 100 + preNumber
}

val githubRepo: String = (project.findProperty("plugo.githubRepo") as String?) ?: "aksharganji23/Plugo"

// Release signing: environment variables (GitHub Actions) or keystore.properties (local). Never commit secrets.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(env: String, prop: String): String? =
    System.getenv(env)?.takeIf { it.isNotBlank() } ?: keystoreProps.getProperty(prop)

val releaseStoreFile = signingValue("PLUGO_KEYSTORE_FILE", "storeFile")
val hasReleaseKey = releaseStoreFile != null && rootProject.file(releaseStoreFile).exists()

android {
    namespace = "com.aksharganji23.plugo"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.aksharganji23.plugo"
        minSdk = 26
        targetSdk = 35
        versionCode = versionCodeOf(appVersion)
        versionName = appVersion
        buildConfigField("String", "GITHUB_REPO", "\"$githubRepo\"")
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile!!)
                storePassword = signingValue("PLUGO_KEYSTORE_PASSWORD", "storePassword")
                keyAlias = signingValue("PLUGO_KEY_ALIAS", "keyAlias")
                keyPassword = signingValue("PLUGO_KEY_PASSWORD", "keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasReleaseKey) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources { excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/*.version", "/kotlin/**", "DebugProbesKt.bin") }
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    // Deliberately tiny: Compose + Material 3 only. No Room, no WorkManager, no analytics, no ads.
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
