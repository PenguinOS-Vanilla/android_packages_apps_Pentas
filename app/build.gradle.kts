import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("kotlin-kapt")
}

android {
    namespace = "org.yasvara.pentas"
    compileSdk = 36

    defaultConfig {
        applicationId =  "org.yasvara.pentas"
        minSdk = 36
        targetSdk = 36
        versionCode = 100
        versionName = "0.2"
    }
    signingConfigs {
        create("platform") {
            storeFile = file("platform.jks")
            storePassword = "android"
            keyAlias = "platform"
            keyPassword = "android"
        }
    }
    buildTypes {
        getByName("debug") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("platform")
        }
        getByName("release") {
            isDebuggable = false
            signingConfig = signingConfigs.getByName("platform")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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

    sourceSets {
        named("main") {
            aidl.srcDirs("src/main/java")
        }
    }

    buildFeatures {
        aidl = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.add("-Xannotation-default-target=param-property")
    }
}

kapt {
    correctErrorTypes = true
}

// Resolve Yasvara App SDK:
// 1. Explicit -Pyasvara.sdk.dir=<path>
// 2. Local workspace export (../../../work/yasvara-app-sdk/stage) unless -Pyasvara.sdk.standalone=true
// 3. Auto-download release archive from GitHub Releases (cached in .yasvara-sdk/<tag>)
val sdkStandalone = providers.gradleProperty("yasvara.sdk.standalone").orNull?.toBoolean() == true
val sdkTag = providers.gradleProperty("yasvaraSdkTag").getOrElse("sdk-17.0")
val sdkRepo = providers.gradleProperty("yasvaraSdkRepo").getOrElse("Yasvara/android_vendor_yasvara")
val explicitSdkDir = providers.gradleProperty("yasvara.sdk.dir").orNull?.let { file(it) }
val localStageDir = rootDir.resolve("../../../work/yasvara-app-sdk/stage")
val cachedSdkDir = rootDir.resolve(".yasvara-sdk/$sdkTag")

val sdkDir: File = when {
    explicitSdkDir != null -> explicitSdkDir
    !sdkStandalone && localStageDir.resolve("manifest.json").isFile -> localStageDir
    else -> {
        if (!cachedSdkDir.resolve("manifest.json").isFile) {
            cachedSdkDir.mkdirs()
            val archive = cachedSdkDir.resolve("yasvara-app-sdk.tar.zst")
            val url = "https://github.com/$sdkRepo/releases/download/$sdkTag/yasvara-app-sdk.tar.zst"
            logger.lifecycle("Downloading Yasvara App SDK ($sdkTag) from $url ...")
            val dl = ProcessBuilder("curl", "-fSL", "--retry", "3", "-o", archive.absolutePath, url)
                .inheritIO().start().waitFor()
            check(dl == 0) { "Failed to download Yasvara App SDK from $url (exit $dl)" }
            val ex = ProcessBuilder("tar", "--zstd", "-xf", archive.absolutePath, "-C", cachedSdkDir.absolutePath)
                .inheritIO().start().waitFor()
            check(ex == 0) { "Failed to extract ${archive.absolutePath} (exit $ex)" }
            archive.delete()
        }
        cachedSdkDir
    }
}

val frameworkStubJar = sdkDir.resolve("stubs/framework.jar")
check(frameworkStubJar.isFile) { "Missing ${frameworkStubJar.absolutePath} in Yasvara App SDK" }

val pentasSdkJars = listOf(
    "libs/SettingsLibDisplayUtils.jar",
    "libs/rekam-core.jar",
    "libs/rekam-client.jar",
    "libs/rekam-client-java.jar",
    "libs/yasvara.pantau-java.jar",
).map { sdkDir.resolve(it) }.filter { it.isFile }

val pentasSdkAars = listOf(
    "aars/rekam-controls.aar",
).map { sdkDir.resolve(it) }.filter { it.isFile }

dependencies {
    compileOnly(fileTree(mapOf("dir" to "../system_libs", "include" to listOf("*.jar"))))
    compileOnly(files(frameworkStubJar))
    implementation(files(pentasSdkJars))
    implementation(files(pentasSdkAars))
    implementation("androidx.activity:activity-compose:1.12.2")
    implementation(platform("androidx.compose:compose-bom:2025.12.01"))
    implementation("androidx.compose.material3:material3:1.5.0-alpha16")
    implementation("androidx.compose.ui:ui:1.10.0")
    implementation("androidx.compose.ui:ui-graphics:1.10.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("com.google.code.gson:gson:2.13.2")
    implementation("com.google.dagger:hilt-android:2.60.1")
    kapt("com.google.dagger:hilt-compiler:2.60.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    doFirst {
        val prev = libraries.from.toList()
        libraries.setFrom(frameworkStubJar, prev)
    }
}

tasks.withType<JavaCompile>().configureEach {
    doFirst {
        classpath = files(frameworkStubJar) + classpath
    }
}
