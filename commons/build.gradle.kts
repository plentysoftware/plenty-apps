import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.library)
    // applied below, unless the build uses the Room code kept in src/room (see "plenty.commons.prebuiltRoom")
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.parcelize)
    alias(libs.plugins.detekt)
    `maven-publish`
}

/**
 * The shared contacts database's code (Room) is normally made by KSP while building. KSP can't run with Gradle's
 * isolated projects yet ("cannot access task dependencies directly", Plenty Mail), so an app that wants isolated
 * projects sets `plenty.commons.prebuiltRoom=true` in its gradle.properties: then the copy of that code kept in
 * src/room is used and KSP isn't applied at all. CI checks the copy is exactly what KSP makes (build.yml).
 */
// An app that brings plenty-apps in with includeBuild (Plenty Mail) can't hand an included build its
// gradle.properties, so it's also read as a system property: `systemProp.plenty.commons.prebuiltRoom=true`.
val prebuiltRoom = (
    providers.gradleProperty("plenty.commons.prebuiltRoom").orNull
        ?: providers.systemProperty("plenty.commons.prebuiltRoom").orNull
    ) == "true"
if (!prebuiltRoom) apply(plugin = "com.google.devtools.ksp")

group = "org.plentysoftware"
version = findProperty("VERSION")?.toString() ?: System.getenv("VERSION") ?: "1.0.0"

android {
    namespace = "org.fossify.commons"

    compileSdk = libs.versions.app.build.compileSDKVersion.get().toInt()

    defaultConfig {
        minSdk = libs.versions.app.build.minimumSDK.get().toInt()
        vectorDrawables.useSupportLibrary = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            consumerProguardFiles("consumer-rules.pro")
        }
    }

    publishing {
        singleVariant("release") {}
    }

    buildFeatures {
        viewBinding = true
        compose = true
    }

    compileOptions {
        val currentJavaVersionFromLibs =
            JavaVersion.valueOf(libs.versions.app.build.javaVersion.get())
        sourceCompatibility = currentJavaVersionFromLibs
        targetCompatibility = currentJavaVersionFromLibs
    }

    tasks.withType<KotlinCompile> {
        compilerOptions.jvmTarget.set(
            JvmTarget.fromTarget(project.libs.versions.app.build.kotlinJVMTarget.get())
        )
        compilerOptions.freeCompilerArgs.set(
            listOf(
                "-opt-in=kotlin.RequiresOptIn",
                "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
                "-opt-in=androidx.compose.material.ExperimentalMaterialApi",
                "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
                "-Xcontext-parameters"
            )
        )
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = true
        warningsAsErrors = false
        baseline = file("lint-baseline.xml")
        // next to commons/ (the repo root, or the plenty-apps submodule's root inside an app): not rootProject, which
        // is the app when commons is a submodule, and which Gradle's isolated projects don't allow touching
        lintConfig = file("../lint.xml")
    }

    sourceSets {
        getByName("main").java.directories.add("src/main/kotlin")
        if (prebuiltRoom) getByName("main").java.directories.add("src/room/kotlin")
    }
}

publishing.publications {
    create<MavenPublication>("release") {
        afterEvaluate {
            from(components["release"])
        }
    }
}

detekt {
    baseline = file("detekt-baseline.xml")
    config.setFrom(file("../detekt.yml"))
    buildUponDefaultConfig = true
    allRules = false
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.zxing.core)
    // the QR code scanner (camera); Apache-2.0
    implementation(libs.zxing.embedded) { isTransitive = false }
    testImplementation(libs.junit)
    api(libs.kotlin.immutable.collections)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.biometric.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.startup)
    api(libs.androidx.work.runtime.ktx)
    implementation(libs.ez.vcard)

    implementation(libs.bundles.lifecycle)
    implementation(libs.bundles.compose)
    implementation(libs.compose.view.binding)
    debugImplementation(libs.bundles.compose.preview)

    api(libs.joda.time)
    api(libs.recyclerView.fastScroller)
    api(libs.reprint)
    api(libs.rtl.viewpager)
    api(libs.patternLockView)
    api(libs.androidx.core.ktx)
    api(libs.androidx.appcompat)
    api(libs.material)
    api(libs.gson)

    // (no Glide compiler: the shared code has no Glide module for it to make anything from)
    api(libs.glide)

    api(libs.bundles.room)
    if (!prebuiltRoom) add("ksp", libs.androidx.room.compiler)
    detektPlugins(libs.compose.detekt)
}

if (!prebuiltRoom) {
    extensions.configure<com.google.devtools.ksp.gradle.KspExtension>("ksp") {
        arg("room.schemaLocation", "$projectDir/schemas")
    }
}
