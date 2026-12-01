import java.net.URI
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

fun readProperties(file: File) = Properties().apply {
    if (file.isFile) file.reader(Charsets.UTF_8).use { load(it) }
}

val localSettings = readProperties(rootProject.file("local.properties"))
val privatePath = System.getenv("UNITE_PRIVATE_PROPERTIES") ?: localSettings.getProperty("UNITE_PRIVATE_PROPERTIES")
val privateSettings = privatePath?.let {
    val file = rootProject.file(it)
    require(file.isFile) { "UNITE_PRIVATE_PROPERTIES must point to a readable file" }
    readProperties(file)
} ?: Properties()

fun setting(name: String, fallback: String = ""): String =
    System.getenv(name) ?: privateSettings.getProperty(name) ?: localSettings.getProperty(name) ?: fallback

// Keep each credential pair from one source. An override must supply both fields together.
val credentialPair = listOf(
    System.getenv("UNITE_CLIENT_ID") to System.getenv("UNITE_SECRET_KEY"),
    privateSettings.getProperty("UNITE_CLIENT_ID", privateSettings.getProperty("CLIENT_ID")) to
        privateSettings.getProperty("UNITE_SECRET_KEY", privateSettings.getProperty("API_KEY")),
    localSettings.getProperty("UNITE_CLIENT_ID") to localSettings.getProperty("UNITE_SECRET_KEY")
).firstOrNull { (id, key) -> id != null || key != null }
require(credentialPair == null || (!credentialPair.first.isNullOrBlank() && !credentialPair.second.isNullOrBlank())) {
    "Supply UNITE_CLIENT_ID and UNITE_SECRET_KEY together in the same source"
}

fun origin(name: String, fallback: String): String {
    val value = setting(name, fallback).trimEnd('/')
    val uri = URI(value)
    require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.rawPath.isNullOrEmpty() &&
        uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null) {
        "$name must be an HTTPS origin without a path, credentials, query, or fragment"
    }
    return value
}

fun javaString(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\""

val demoStore = setting("DEMO_STORE_FILE")
val demoFields = mapOf(
    "UNITE_CLIENT_ID" to credentialPair?.first.orEmpty(),
    "UNITE_SECRET_KEY" to credentialPair?.second.orEmpty(),
    "UNITE_UID" to setting("UNITE_UID"),
    "UNITE_COMPONENT_BASE_URL" to origin("UNITE_COMPONENT_BASE_URL", "https://openapi.minigame.ai"),
    "UNITE_EVENT_BASE_URL" to origin("UNITE_EVENT_BASE_URL", "https://stats.minigame.com")
)

android {
    namespace = "com.unite.sdk.demo"
    compileSdk = 36

    signingConfigs {
        if (demoStore.isNotBlank()) {
            create("customerRelease") {
                storeFile = rootProject.file(demoStore)
                storePassword = setting("DEMO_STORE_PASSWORD")
                keyAlias = setting("DEMO_KEY_ALIAS", "demo")
                keyPassword = setting("DEMO_KEY_PASSWORD")
            }
        }
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    defaultConfig {
        applicationId = "com.unite.sdk.demo.customer"
        minSdk = 24
        targetSdk = 36
        versionCode = 20261201
        versionName = "1.2.4"
        demoFields.forEach { (name, value) -> buildConfigField("String", name, javaString(value)) }
        listOf("HALL", "BIG_CARD", "THREE_CARDS", "BIG_VIDEO", "NEW_GAMES", "RANDOM_GAMES",
            "HISTORY_GAMES", "GAME_FLOW", "LONG_BANNER", "EXIT_RECOMMENDATION", "EXIT_AD").forEach { type ->
            val name = "UNITE_${type}_SLOT_ID"
            buildConfigField("String", name, javaString(setting(name)))
        }
        buildConfigField("boolean", "UNITE_M_ICON_ENABLED", setting("UNITE_M_ICON_ENABLED", "false").toBooleanStrict().toString())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (demoStore.isNotBlank()) signingConfig = signingConfigs.getByName("customerRelease")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions { jvmTarget = "11" }
}

dependencies {
    implementation(project(":unite_sdk_lib"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.swiperefreshlayout)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
