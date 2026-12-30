import com.android.build.gradle.internal.dsl.BaseAppModuleExtension
import org.gradle.api.tasks.testing.Test
import java.io.File
import java.util.Properties

plugins {
    id("com.android.application") version "8.13.2"
    id("org.jetbrains.kotlin.android") version "2.1.21"
}

// Release signing: a project-local keystore.properties file
// (storeFile=/storePassword=/keyAlias=/keyPassword=) if present; the file is
// gitignored and must never be committed. A checkout without that key still
// builds the debug variant (and an unsigned release).
val releaseKeystoreProps = File(rootDir, "keystore.properties")
val releaseSigning: Properties? = if (releaseKeystoreProps.isFile) {
    Properties().apply { releaseKeystoreProps.inputStream().use { load(it) } }
} else null

extensions.configure<BaseAppModuleExtension>("android") {
    namespace = "com.deletehorizon.homewidget"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.deletehorizon.homewidget"
        minSdk = 31
        targetSdk = 36
        versionCode = 15
        versionName = "1.10.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseSigning != null) {
            create("release") {
                storeFile = file(releaseSigning.getProperty("storeFile"))
                storePassword = releaseSigning.getProperty("storePassword")
                keyAlias = releaseSigning.getProperty("keyAlias")
                keyPassword = releaseSigning.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseSigning != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = false
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1"
            )
        }
    }
}

// One small test fork for low-memory environments.
tasks.withType<Test>().configureEach {
    maxHeapSize = "512m"
    minHeapSize = "128m"
    forkEvery = 0
    maxParallelForks = 1
    systemProperty("robolectric.dependency.repo.id", "mavenCentral")
}

dependencies {
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.test:core-ktx:1.6.1")
}
