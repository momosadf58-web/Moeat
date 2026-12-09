import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "de.mo.moeat"
    compileSdk = 35
    buildToolsVersion = "35.0.1"

    defaultConfig {
        applicationId = "de.mo.moeat"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "1.1.0"
    }

    // Release-Schlüssel liegt nur auf dem Laptop, nie in Git:
    // %LOCALAPPDATA%\Moeat\Schluessel\signing.properties (storeFile, storePassword, keyAlias, keyPassword)
    val signingFile = file(System.getenv("MOEAT_SIGNING") ?: "${System.getenv("LOCALAPPDATA")}/Moeat/Schluessel/signing.properties")
    if (signingFile.exists()) {
        val p = Properties().apply { signingFile.inputStream().use { load(it) } }
        signingConfigs {
            create("release") {
                storeFile = file(p.getProperty("storeFile"))
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
        )
    }
    buildFeatures { compose = true }
    lint { checkReleaseBuilds = false }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
    androidResources { noCompress += listOf("json") }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("androidx.camera:camera-camera2:1.4.0")
    implementation("androidx.camera:camera-lifecycle:1.4.0")
    implementation("androidx.camera:camera-view:1.4.0")
    testImplementation("junit:junit:4.13.2")
}

tasks.withType<Test>().configureEach {
    systemProperty("moeat.assets", file("src/main/assets").absolutePath)
    // The real-seed tests read these files, so changed recipes or ingredients must rerun them.
    inputs.dir("src/main/assets/seed")
    // Live Gemini tests run only with GEMINI_KEY set (never stored); then the task must not be skipped as up to date.
    System.getenv("GEMINI_KEY")?.let { environment("GEMINI_KEY", it); outputs.upToDateWhen { false } }
    System.getenv("MOEAT_TEST_PHOTOS")?.let { environment("MOEAT_TEST_PHOTOS", it) }
    listOf("MOEAT_IMPORT_LINKS", "MOEAT_IMPORT_OUT").forEach { name -> System.getenv(name)?.let { environment(name, it) } }
    testLogging { events("passed", "failed"); showStandardStreams = false }
}
