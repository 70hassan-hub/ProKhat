// Merge into android/app/build.gradle.kts to brand the APK as ProKhat (installable side-by-side with stock ProCraft)

android {
    defaultConfig {
        applicationId = "com.prokhat.studio"
        resValue("string", "app_name", "ProKhat")
    }

    buildTypes {
        release {
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
                "proguard-prokhat.pro"
            )
        }
    }
}

dependencies {
    implementation("androidx.input:input-motionprediction:1.0.1")
}
