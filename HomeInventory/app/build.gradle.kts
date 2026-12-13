import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.home.inventory"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.home.inventory"
        minSdk = 35
        targetSdk = 35
        versionCode = 7
        versionName = "1.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // 发布签名从本地读取：密钥和口令留在源码之外（local.properties 已被 git 忽略，也可用环境变量）
    signingConfigs {
        create("release") {
            val props = Properties()
            val localProperties = rootProject.file("local.properties")
            if (localProperties.exists()) {
                localProperties.inputStream().use { props.load(it) }
            }
            val keystorePath = props.getProperty("release.keystore")
                ?: System.getenv("HOME_INVENTORY_KEYSTORE")
            if (!keystorePath.isNullOrBlank()) {
                storeFile = rootProject.file(keystorePath)
                storePassword = props.getProperty("release.keystore.password")
                    ?: System.getenv("HOME_INVENTORY_KEYSTORE_PASSWORD")
                keyAlias = props.getProperty("release.key.alias")
                    ?: System.getenv("HOME_INVENTORY_KEY_ALIAS")
                keyPassword = props.getProperty("release.key.password")
                    ?: System.getenv("HOME_INVENTORY_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // 没有配置密钥时保持未签名，构建照常进行
            val releaseSigning = signingConfigs.getByName("release")
            if (releaseSigning.storeFile != null) {
                signingConfig = releaseSigning
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = true
    }

    packaging {
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.android.material:material:1.12.0")

    // 纯逻辑单元测试（可在构建机上直接跑）
    testImplementation("junit:junit:4.13.2")

    // SQLite 事务与升级场景需要设备或模拟器
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
}
