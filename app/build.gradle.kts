import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    id("com.android.application")
}

android {
    namespace = "dev.aatelegram"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "dev.aatelegram.notifications"
        minSdk = 31
        targetSdk = 37
        versionCode = 3
        versionName = "0.3"
    }

    buildTypes {
        release {
            // Personal sideload build, signed with the debug key.
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.car.app:app:1.7.0")
    implementation("androidx.media:media:1.7.0")
}
