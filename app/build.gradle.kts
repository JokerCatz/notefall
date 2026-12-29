import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing: the properties file NOTEFALL_SIGNING names, else the one in ~/.config. It and the
// keystore stay outside the repository; without it the release APK is built unsigned.
val namedSigningFile: File? = providers.environmentVariable("NOTEFALL_SIGNING").orNull?.let { rootProject.file(it) }
val signingFile: File = namedSigningFile
    ?: File(System.getProperty("user.home"), ".config/notefall/signing.properties")

android {
    namespace = "pro.ox1ab.notefall"
    compileSdk = 36

    defaultConfig {
        applicationId = "pro.ox1ab.notefall"
        minSdk = 28
        targetSdk = 36
        // versionCode is major * 10000 + minor * 100 + patch of versionName.
        versionCode = 100
        versionName = "0.1.0"
    }

    signingConfigs {
        if (signingFile.isFile) {
            create("release") {
                val signing = Properties().apply { signingFile.inputStream().use(::load) }
                fun value(key: String) = requireNotNull(signing.getProperty(key)) { "$signingFile has no $key" }
                // A relative storeFile is beside the properties file.
                storeFile = signingFile.absoluteFile.parentFile.resolve(value("storeFile"))
                storePassword = value("storePassword")
                keyAlias = value("keyAlias")
                keyPassword = value("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // The libraries bring their own keep rules, and the app uses no reflection.
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // The language can be chosen in the app, so a bundle must carry them all.
    bundle {
        language {
            enableSplit = false
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// A properties file that was named and is not there is a mistake, not a wish for an unsigned APK.
if (namedSigningFile != null && !namedSigningFile.isFile) {
    val missing = namedSigningFile.path
    val checkSigning by tasks.registering {
        doLast { throw GradleException("NOTEFALL_SIGNING names $missing, which is not a file") }
    }
    tasks.matching { it.name == "packageRelease" || it.name == "packageReleaseBundle" }.configureEach {
        dependsOn(checkSigning)
    }
}

// Tests read these besides the classes: the optional library folder, and the strings of each language.
tasks.withType<Test>().configureEach {
    inputs.property("library", providers.environmentVariable("NOTEFALL_LIBRARY").orElse(""))
    inputs.dir("src/main/res").withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("resources")
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.05.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core:1.18.0")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // the real org.json for the JVM tests: Android's is a stub there
}
