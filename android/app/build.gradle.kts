import java.util.zip.ZipFile
import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val offlineGlyphs = tasks.register<Sync>("offlineGlyphs") {
    from("../core/maps/renderer/src/main/assets/pilot-v1") {
        include("fonts/Pilot/*.pbf", "NotoSans*-OFL.txt")
    }
    into(layout.buildDirectory.dir("generated/offlineGlyphs"))
}
tasks.named("preBuild") { dependsOn(offlineGlyphs) }

android {
    namespace = "org.aeronavis.app"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "org.aeronavis.app"
        minSdk = 29
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "SARVAM_PROXY_BASE_URL", "\"https://aeronavis.onrender.com\"")
        targetSdk = 36
        val publisher = providers.gradleProperty("indiaPublisherSpki").orNull.orEmpty()
        require(publisher.matches(Regex("[A-Za-z0-9+/]*={0,2}"))) { "Expected base64 publisher SPKI" }
        buildConfigField("String", "INDIA_PUBLISHER_SPKI", "\"$publisher\"")
        buildConfigField("String", "LAB_CATALOG", "\"\"")
        versionCode = 1
        versionName = "0.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets.getByName("main") {
        assets.directories.add("build/generated/offlineGlyphs")
        kotlin.directories.add("../feature/driving/src/ui/kotlin")
        kotlin.directories.add("../feature/summary/src/main/kotlin")
        resources.directories.add("../feature/summary/src/main/resources")
    }
    sourceSets.getByName("debug") {
        kotlin.directories.add("../feature/region-manager/src/ui/kotlin")
        kotlin.directories.add("../feature/preview/src/ui/kotlin")
        assets.directories.add("../feature/region-manager/demo")
    }
    providers.gradleProperty("routingWorkload").orNull?.let { path ->
        val copyRoutes = tasks.register<Sync>("routingWorkloadAsset") {
            from(file(path)) { rename { "routing.tsv" } }
            into(layout.buildDirectory.dir("generated/routingWorkload"))
        }
        sourceSets.getByName("androidTest").assets.directories.add("build/generated/routingWorkload")
        tasks.named("preBuild") { dependsOn(copyRoutes) }
    }
    providers.gradleProperty("osmLabDirectory").orNull?.let { path ->
        val labTestPack = tasks.register<Sync>("labTestPack") {
            from(path) { include("in-del-pragati-lab/*/pack.zip") }
            into(layout.buildDirectory.dir("generated/labTestPack"))
        }
        sourceSets.getByName("androidTest").assets.directories.add("build/generated/labTestPack")
        tasks.named("preBuild") { dependsOn(labTestPack) }
    }
    signingConfigs {
        create("release") {
            val keystorePath = providers.environmentVariable("AERONAVIS_KEYSTORE_PATH").orNull
            val keystorePassword = providers.environmentVariable("AERONAVIS_KEYSTORE_PASSWORD").orNull
            val keyAliasVal = providers.environmentVariable("AERONAVIS_KEY_ALIAS").orNull
            val keyPasswordVal = providers.environmentVariable("AERONAVIS_KEY_PASSWORD").orNull
            if (!keystorePath.isNullOrBlank() && !keystorePassword.isNullOrBlank() && !keyAliasVal.isNullOrBlank() && !keyPasswordVal.isNullOrBlank()) {
                storeFile = file(keystorePath)
                storePassword = keystorePassword
                keyAlias = keyAliasVal
                keyPassword = keyPasswordVal
            }
        }
    }
    buildTypes.named("debug") {
        providers.gradleProperty("osmLabDirectory").orNull?.let { path ->
            // Private sandbox for opt-in tests that write history across process restarts.
            if (providers.gradleProperty("isolatedJourney").orNull == "true") {
                applicationIdSuffix = ".journey"
            }
            val lab = file(path)
            val key = lab.resolve("publisher.spki").readText().trim()
            require(key.matches(Regex("[A-Za-z0-9+/]+={0,2}")))
            val catalog = ZipFile(lab.resolve("catalog.zip")).use { zip ->
                val bytes = zip.getInputStream(zip.getEntry("all_india_regions.json")).use { it.readNBytes(16385) }
                require(bytes.size <= 16384)
                Base64.getEncoder().encodeToString(bytes)
            }
            buildConfigField("String", "INDIA_PUBLISHER_SPKI", "\"$key\"")
            buildConfigField("String", "LAB_CATALOG", "\"$catalog\"")
        }
        val origin = providers.gradleProperty("voiceProxyOrigin").orNull.orEmpty()
        require(origin.isEmpty() || origin.matches(Regex("https://[A-Za-z0-9.-]+(:[0-9]{1,5})?/?"))) {
            "voiceProxyOrigin must be a bare HTTPS origin without credentials"
        }
        buildConfigField("String", "VOICE_PROXY_ORIGIN", "\"$origin\"")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation("org.maplibre.gl:android-sdk:11.13.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation(project(":core:storage:history"))
    implementation("androidx.sqlite:sqlite-bundled:2.5.2")
    implementation(project(":core:voice"))
    implementation(project(":core:sensors"))
    implementation(project(":core:fusion"))
    implementation(project(":core:navigation"))
    implementation(project(":feature:driving"))
    implementation(project(":feature:region-manager"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    debugImplementation(project(":feature:preview"))
    implementation(project(":core:maps:router"))
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("com.google.ai.edge.litert:litert:1.0.1")
    val composeBom = platform("androidx.compose:compose-bom:2025.08.01")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}

tasks.withType<Test>().configureEach {
    inputs.file("src/main/AndroidManifest.xml")
    if (providers.gradleProperty("verifyPilotReader").orNull == "true") {
        val repo = rootProject.projectDir.parentFile
        inputs.files(fileTree(repo.resolve("ml/src/data")) { include("**/*.py") })
        systemProperty("pilotReaderRoot", repo.absolutePath)
    }
}

androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) { variant ->
    variant.hostTests.getValue(com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE).enable = true
}
