plugins {
    kotlin("jvm")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    sourceSets.test { kotlin.srcDir("src/ui/kotlin") }
}
java { targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    compileOnly("org.jetbrains.compose.runtime:runtime-desktop:1.8.2")
    api(project(":core:storage:regions"))
    implementation("androidx.sqlite:sqlite-bundled:2.5.2")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("com.google.code.gson:gson:2.11.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.compose.material3:material3-desktop:1.8.2")
    testImplementation("org.jetbrains.compose.ui:ui-desktop:1.8.2")
    val os = System.getProperty("os.name")
    val platform = when {
        os.startsWith("Mac") -> "macos"
        os.startsWith("Windows") -> "windows"
        else -> "linux"
    }
    val arch = if (System.getProperty("os.arch") == "aarch64") "arm64" else "x64"
    testRuntimeOnly("org.jetbrains.skiko:skiko-awt-runtime-$platform-$arch:0.9.4.2")
}

tasks.test {
    inputs.dir("demo")
    systemProperty("java.awt.headless", "true")
    testLogging.showStandardStreams = true
}

tasks.register<Exec>("offlineTest") {
    dependsOn(tasks.testClasses)
    val runtime = sourceSets.test.get().runtimeClasspath
    inputs.files(runtime)
    doFirst {
        commandLine("/usr/bin/sandbox-exec", "-p", "(version 1)(allow default)(deny network*)",
            "${System.getProperty("java.home")}/bin/java", "-Djava.awt.headless=true",
            "-cp", runtime.asPath, "org.junit.runner.JUnitCore", "org.aeronavis.regions.RegionManagerTest")
    }
}
