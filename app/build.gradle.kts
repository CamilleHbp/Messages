plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

fun androidVersionCode(version: String): Int {
    val parts = version.split('.')
    require(parts.size == 3 && parts.all { it.matches(Regex("0|[1-9][0-9]*")) }) {
        "Expected a numeric major.minor.patch version, got $version"
    }
    val (major, minor, patch) = parts.map { it.toInt() }
    require(minor in 0..999 && patch in 0..999) { "Minor and patch must fit three digits" }
    val code = major * 1_000_000L + minor * 1_000L + patch
    require(code in 1L..2_100_000_000L) { "Invalid Android version code for $version" }
    return code.toInt()
}

android {
    namespace = "com.anindra.messages"
    compileSdk = 36

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    defaultConfig {
        resValue("string", "camille_update_app_id", "messages")
        applicationId = "com.anindra.messages"
        minSdk = 29
        targetSdk = 36
        versionName = "1.0.32"
        versionCode = androidVersionCode(requireNotNull(versionName))
    }

    // RELEASE_KEYSTORE lets a throwaway key stand in for a side build without
    // swapping the real release.keystore out of the way.
    val releaseKeystore = file(System.getenv("RELEASE_KEYSTORE") ?: "${rootProject.projectDir}/release.keystore")

    signingConfigs {
        create("release") {
            val ksFile = releaseKeystore
            if (ksFile.exists()) {
                val storePass = System.getenv("KEYSTORE_PASSWORD")
                val keyPass = System.getenv("KEY_PASSWORD")
                if (storePass != null && keyPass != null) {
                    storeFile = ksFile
                    storePassword = storePass
                    keyAlias = "messages"
                    keyPassword = keyPass
                }
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            val ksFile = releaseKeystore
            signingConfig = if (ksFile.exists() &&
                System.getenv("KEYSTORE_PASSWORD") != null &&
                System.getenv("KEY_PASSWORD") != null
            ) {
                signingConfigs.getByName("release")
            } else {
                null
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        buildConfig = true
        resValues = true
        compose = true
    }
    testOptions {
        // android.util.Log and friends throw in local unit tests, which makes
        // any code that only logs a problem untestable. Returning defaults keeps
        // the logging (which is how import problems get diagnosed on a device)
        // without needing a Robolectric runner for pure-logic tests.
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.lifecycle:lifecycle-process:2.9.1")
    implementation(files("libs/camille-updater-1.0.7.aar"))
    implementation(project(":mms"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.work.runtime)
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.fragment:fragment-ktx:1.9.1")
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.libphone)
    implementation(libs.coil.compose)
    debugImplementation(libs.androidx.ui.tooling)
    testImplementation("junit:junit:4.13.2")

    // Test-only: production still sends through the vendored stack. This is
    // what lets the interop test prove the two stacks read each other's PDUs
    // before the app is switched over to :mms.
    testImplementation(project(":mms"))
    // Real org.json on the unit-test classpath; the android.jar stubs throw.
    testImplementation("org.json:json:20260814")
}
