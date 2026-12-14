plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.google.mlkit.samples.nl.translate"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.group11.aimlkit_translationapp"
        minSdk = 21
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        vectorDrawables.useSupportLibrary = true
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    lint {
        disable += "Instantiatable"
    }
}

dependencies {
    implementation(project(":internal:chooserx"))
    implementation(libs.mlkit.translate)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.lifecycle.extensions)
    implementation(libs.material)
    implementation(libs.commons.collections4)
    implementation(libs.guava)
}
