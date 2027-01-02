import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.compose)
    alias(libs.plugins.serialization)
}

android {
    namespace = "com.swayamn72.velocity"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.swayamn72.velocity"
        // Android 8, from 2017.
        minSdk = 26
        // Android 16, the newest version the tests can play.
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        // The same value as GOOGLE_CLIENT_ID on the backend. It is a public ID, not a secret.
        buildConfigField(
            "String",
            "GOOGLE_SERVER_CLIENT_ID",
            "\"1036663808533-gfov7murpv2dhpa0hsh4femv0i0n2bpd.apps.googleusercontent.com\"",
        )
    }

    buildTypes {
        debug {
            // In the emulator, this address is the PC itself.
            buildConfigField("String", "API_BASE_URL", "\"http://10.0.2.2:8080\"")
        }
        release {
            buildConfigField("String", "API_BASE_URL", "\"https://not-set-up-yet.invalid\"")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions.unitTests {
        // The tests draw real screens on the PC, without a phone or an emulator.
        isIncludeAndroidResources = true
        all {
            it.maxHeapSize = "1536m"
            it.maxParallelForks = 2
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            it.systemProperty("screens", layout.buildDirectory.dir("screens").get().asFile.path)
        }
    }
}

kotlin.compilerOptions {
    jvmTarget = JvmTarget.JVM_17
    allWarningsAsErrors = true
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.code.scanner)
    implementation(libs.compose.material3)
    implementation(libs.concentus)
    implementation(libs.coroutines)
    implementation(libs.credentials)
    implementation(libs.credentials.play)
    implementation(libs.exif)
    implementation(libs.googleid)
    implementation(libs.lifecycle.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.maplibre)
    implementation(libs.navigation)
    implementation(libs.okhttp)
    implementation(libs.serialization)
    implementation(libs.zxing)

    debugImplementation(libs.compose.test.manifest)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.test)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
