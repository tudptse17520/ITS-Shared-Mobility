import java.net.URI
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

fun resolveConfig(key: String, defaultValue: String = ""): String {
    val gradleProp = project.findProperty(key)?.toString()?.takeIf { it.isNotBlank() }
    val localProp = localProps.getProperty(key)?.takeIf { it.isNotBlank() }
    val envProp = System.getenv(key)?.takeIf { it.isNotBlank() }
    return gradleProp ?: localProp ?: envProp ?: defaultValue
}

val releaseSigningVariables = listOf(
    "ITS_RELEASE_STORE_FILE",
    "ITS_RELEASE_STORE_PASSWORD",
    "ITS_RELEASE_KEY_ALIAS",
    "ITS_RELEASE_KEY_PASSWORD",
)
val releaseSigning = releaseSigningVariables.associateWith { providers.environmentVariable(it).orNull }
val hasReleaseSigning = releaseSigning.values.any { !it.isNullOrBlank() }
require(!hasReleaseSigning || releaseSigning.values.all { !it.isNullOrBlank() }) {
    "Set all ITS_RELEASE_* signing variables together or leave them unset to build an unsigned APK."
}

android {
    namespace = "vn.edu.ut.its.mobility"
    compileSdk = 35

    defaultConfig {
        applicationId = "vn.edu.ut.its.mobility"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        val apiBaseUrl = resolveConfig(
            "API_BASE_URL",
            resolveConfig("itsApiBaseUrl", "http://10.0.2.2:8080/api/v1/")
        )
        val vietmapKey = resolveConfig("VIETMAP_API_KEY", "")
        val mapsApiKey = resolveConfig("MAPS_API_KEY", "MAPS_API_KEY_PLACEHOLDER")

        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
        buildConfigField("String", "VIETMAP_API_KEY", "\"$vietmapKey\"")
        manifestPlaceholders["MAPS_API_KEY"] = mapsApiKey
        manifestPlaceholders["allowCleartextTraffic"] = "false"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("itsRelease") {
                storeFile = rootProject.file(releaseSigning.getValue("ITS_RELEASE_STORE_FILE")!!)
                require(storeFile?.isFile == true) { "ITS_RELEASE_STORE_FILE must point to an existing keystore." }
                storePassword = releaseSigning.getValue("ITS_RELEASE_STORE_PASSWORD")
                keyAlias = releaseSigning.getValue("ITS_RELEASE_KEY_ALIAS")
                keyPassword = releaseSigning.getValue("ITS_RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            manifestPlaceholders["allowCleartextTraffic"] = "true"
        }
        release {
            signingConfig = signingConfigs.findByName("itsRelease")
            val apiBaseUrl = resolveConfig(
                "RELEASE_API_BASE_URL",
                "https://its-shared-mobility-api.onrender.com/api/v1/"
            )
            val apiUri = URI(apiBaseUrl)
            require(apiUri.scheme == "https" && !apiUri.host.isNullOrBlank()
                && apiUri.userInfo == null && apiUri.query == null && apiUri.fragment == null
                && apiBaseUrl.endsWith("/")
            ) { "RELEASE_API_BASE_URL must be an HTTPS API base URL ending in /." }
            buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.2")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Google Maps SDK & Maps Compose (kết hợp TileOverlay VietMap / OSM)
    implementation("com.google.android.gms:play-services-maps:19.0.0")
    implementation("com.google.maps.android:maps-compose:6.1.0")

    // Networking: Retrofit + OkHttp + Gson
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // ZXing QR Code generator & decoder (offline + emulator support)
    implementation("com.google.zxing:core:3.5.3")

    testImplementation("junit:junit:4.13.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
