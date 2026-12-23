import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.2.21"
    `maven-publish`
}

description = "Reads .skr names, the names of Solana Seeker owners, from Kotlin. Unofficial."

// JitPack builds from a tag and says under which coordinates it serves the result.
if (System.getenv("JITPACK") == "true") {
    group = System.getenv("GROUP")
    version = System.getenv("VERSION")
} else {
    group = "io.github.solanachetis"
}

kotlin {
    explicitApi()
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.add("-Xjdk-release=17")
        allWarningsAsErrors.set(true)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
}

dependencies {
    api("com.solanamobile:web3-solana:0.3.1")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    // The live test reads mainnet: only when asked, with SKR_LIVE_NAME=yourname.skr
    inputs.property("liveName", System.getenv("SKR_LIVE_NAME") ?: "")
    testLogging { events("failed", "skipped"); showStandardStreams = true }
}

java {
    withSourcesJar()
}

publishing {
    publications {
        create<MavenPublication>("release") {
            from(components["java"])
            pom {
                name.set("skr-kotlin")
                description.set(provider { project.description })
                url.set("https://github.com/solanachetis/skr-kotlin")
                licenses {
                    license {
                        name.set("Apache License, Version 2.0")
                        url.set("https://www.apache.org/licenses/LICENSE-2.0")
                    }
                }
                scm { url.set("https://github.com/solanachetis/skr-kotlin") }
            }
        }
    }
}

// For tools/android/run.sh: everything the tests need besides our own classes.
tasks.register<Sync>("androidCheckLibs") {
    from(configurations.testRuntimeClasspath)
    into(layout.buildDirectory.dir("on-android/libs"))
}
