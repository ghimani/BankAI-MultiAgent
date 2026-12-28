import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.Copy

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val robolectricMavenSdkJars = file("${System.getProperty("user.home")}/.m2/repository/org/robolectric/android-all-instrumented")
val robolectricFlatDependencyDir = layout.buildDirectory.dir("robolectric-dependencies")
if (robolectricMavenSdkJars.isDirectory) {
    val stageRobolectricSdkJars = tasks.register<Copy>("stageRobolectricSdkJars") {
        from(robolectricMavenSdkJars) {
            include("**/*.jar")
            eachFile { path = name }
            includeEmptyDirs = false
        }
        into(robolectricFlatDependencyDir)
    }
    tasks.withType<Test>().configureEach {
        dependsOn(stageRobolectricSdkJars)
    }
}

android {
    namespace = "com.himani.bankai"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.himani.bankai"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Robolectric's local resolver expects flattened artifact jars. This also avoids
            // URI-escaped Windows profile paths when the username contains spaces.
            if (robolectricMavenSdkJars.isDirectory) {
                it.systemProperty("robolectric.dependency.dir", robolectricFlatDependencyDir.get().asFile.absolutePath)
            }
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    testImplementation(libs.junit)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.robolectric)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
