// Exercise the actual service controller and pilot adapter without an Android SDK.
plugins { kotlin("jvm") }

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    sourceSets.test {
        kotlin.srcDirs("../../release/src", "../../src/main/kotlin", "../../src/debug/kotlin", "../../src/test/kotlin",
            "../../../core/voice/src/main/kotlin", "../../../core/voice/src/test/kotlin",
            "../../../core/fusion/src/main/kotlin", "../../../core/navigation/src/main/kotlin",
            "../../../core/maps/router/src/main/kotlin", "../../../core/sensors/src/main/kotlin")
        kotlin.include("org/aeronavis/app/IndiaRegionController.kt", "org/aeronavis/app/IndiaRegionRouterBridge.kt",
            "org/aeronavis/app/SignedIndiaPackTest.kt", "org/aeronavis/app/IndiaPublication.kt")
        kotlin.include("org/aeronavis/app/TripController*.kt", "org/aeronavis/app/PilotGraph.kt",
            "org/aeronavis/app/trip/**", "com/aeronavis/core/fusion/**", "com/aeronavis/core/voice/**",
            "com/aeronavis/core/navigation/**", "com/aeronavis/core/maps/router/**",
            "com/aeronavis/core/sensors/health/HealthModels.kt", "com/aeronavis/core/sensors/health/SensorHealthMonitor.kt",
            "com/aeronavis/core/sensors/timeline/**", "com/aeronavis/core/sensors/capture/CaptureModels.kt")
        resources.srcDir("../../../feature/region-manager/demo")
    }
}
java { targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    testImplementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation(project(":feature:preview"))
    testImplementation(project(":feature:driving"))
    testImplementation(project(":feature:region-manager"))
    testImplementation("com.google.code.gson:gson:2.11.0")
    testImplementation("junit:junit:4.13.2")
}

val indiaTestPack = tasks.register<Exec>("buildIndiaTestPack") {
    workingDir(rootProject.file("../tools/pack-builder"))
    inputs.files(rootProject.file("../tools/pack-builder/pack_builder.py"),
        rootProject.file("../tools/pack-builder/test_pack_builder.py"))
    val target = layout.buildDirectory.file("test-packs/india.zip")
    inputs.file(rootProject.file("core/maps/renderer/src/main/assets/pilot-v1/tiles/14/11707/6831.pbf"))
    outputs.file(target)
    commandLine("python3", "-c", """
        import pathlib, shutil, sys, tempfile
        from test_pack_builder import india_fixture
        dest = pathlib.Path(sys.argv[1])
        dest.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory() as tmp:
            india_fixture(pathlib.Path(tmp))
            shutil.copyfile(pathlib.Path(tmp) / 'india.zip', dest)
    """.trimIndent(), target.get().asFile.absolutePath)
}

tasks.register<Exec>("offlineTest") {
    dependsOn(tasks.testClasses, indiaTestPack)
    inputs.files(indiaTestPack)
    val archive = layout.buildDirectory.file("test-packs/india.zip")
    val runtime = sourceSets.test.get().runtimeClasspath
    inputs.files(runtime)
    doFirst {
        commandLine("/usr/bin/sandbox-exec", "-p", "(version 1)(allow default)(deny network*)",
            "${System.getProperty("java.home")}/bin/java", "-DindiaTestPack=${archive.get().asFile.absolutePath}",
            "-cp", runtime.asPath,
            "org.junit.runner.JUnitCore", "org.aeronavis.app.trip.coordinator.TripCoordinatorTest",
            "com.aeronavis.core.voice.MayuraTranslatorTest", "org.aeronavis.app.SignedIndiaPackTest")
    }
}

// The same hold decision must be exercised by ordinary CI and the offline audit.
tasks.test {
    dependsOn(indiaTestPack)
    inputs.files(indiaTestPack)
    systemProperty("indiaTestPack", layout.buildDirectory.file("test-packs/india.zip").get().asFile.absolutePath)
    val eligibility = rootProject.file("../docs/validation/qualification/eligibility_table.json")
    inputs.file(eligibility)
    systemProperty("eligibility", eligibility.absolutePath)
}


// Explicit release qualification. Ordinary host tests never require private publisher inputs.
tasks.register<JavaExec>("verifyIndiaPublication") {
    group = "verification"
    dependsOn(":app:assembleRelease", tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("org.aeronavis.app.IndiaPublication")
    val apk = rootProject.layout.projectDirectory.file("app/build/outputs/apk/release/app-release-unsigned.apk")
    val spki = providers.gradleProperty("indiaPublisherSpki")
    val archives = providers.gradleProperty("indiaPackDirectory")
    doFirst {
        require(!spki.orNull.isNullOrBlank()) { "Missing indiaPublisherSpki public key" }
        require(!archives.orNull.isNullOrBlank()) { "Missing absolute indiaPackDirectory" }
        args(apk.asFile.absolutePath, spki.get(), archives.get())
    }
}

// Host-only smoke test. This local catalog and key never enter the application.
tasks.register<JavaExec>("verifyOsmLab") {
    group = "verification"
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("org.aeronavis.app.IndiaPublication")
    val directory = providers.gradleProperty("osmLabDirectory")
    val start = providers.gradleProperty("osmStart")
    val end = providers.gradleProperty("osmEnd")
    doFirst {
        val root = file(directory.get())
        args(root.resolve("catalog.zip"), root.resolve("publisher.spki").readText().trim(), root)
        require(start.isPresent == end.isPresent) { "Supply both route endpoints or neither" }
        if (start.isPresent) args(start.get(), end.get())
    }
}
