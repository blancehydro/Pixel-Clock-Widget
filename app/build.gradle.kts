plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.pixeldeck.clockwidget"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.pixeldeck.clockwidget"
        minSdk = 26
        targetSdk = 36
        versionCode = 9
        versionName = "2.2.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity.ktx)
}
