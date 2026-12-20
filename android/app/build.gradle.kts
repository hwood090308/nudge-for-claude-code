import java.util.Properties

plugins {
    id("com.android.application")
}

// 배포용 서명 정보는 저장소에 넣지 않는다. android/keystore.properties 가 있을 때만 release를 서명한다.
// 예시는 keystore.properties.example 참고.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.reader(Charsets.UTF_8).use { load(it) } // 경로에 한글이 있어도 읽히게
}

android {
    namespace = "com.hyunwoo.claudefocus"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.hyunwoo.claudefocus"
        minSdk = 26
        targetSdk = 37
        versionCode = 3
        versionName = "1.2"
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystoreProps.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}
