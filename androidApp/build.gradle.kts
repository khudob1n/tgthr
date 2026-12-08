import java.net.URI

plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val tokenFile = rootProject.layout.projectDirectory.file("mapbox.token")
val mapboxToken = providers.environmentVariable("MAPBOX_PUBLIC_TOKEN")
    .orElse(providers.fileContents(tokenFile).asText)
    .orElse("")
    .get()
    .trim()

val buildNumber = providers.environmentVariable("TOGETHA_BUILD_NUMBER").orElse("4").get().toInt()
require(buildNumber > 0)

val apiUrl = providers.environmentVariable("TOGETHA_API_URL").orElse("https://194-67-88-51.sslip.io").get()
val endpoint = URI.create(apiUrl)
require(endpoint.scheme == "https" && endpoint.host != null && endpoint.rawUserInfo == null &&
    endpoint.rawQuery == null && endpoint.rawFragment == null) { "TOGETHA_API_URL must be an HTTPS URL" }
val localDebugApi = providers.environmentVariable("TOGETHA_LOCAL_API").orNull == "1"

android {
    namespace = "com.togetha.map"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.togetha.map"
        minSdk = 31
        targetSdk = 36
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
        buildConfigField("String", "API_URL", '"' + apiUrl + '"')
        resValue("string", "mapbox_access_token", mapboxToken)
    }

    buildTypes {
        debug {
            if (localDebugApi) {
                buildConfigField("String", "API_URL", "\"http://10.0.2.2:8766\"")
            }
        }
        create("pilot") {
            initWith(getByName("release"))
            matchingFallbacks += "release"

            // Match the key already installed on the test phones.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures { buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":shared"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
}
