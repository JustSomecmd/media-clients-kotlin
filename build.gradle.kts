// API clients and models shared by Tubedroid (Android) and Winchivist (Compose for Desktop):
// the JRWI archiver's and TubeArchivist's, and later the media coordinator's.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktfmt)
    `java-library`
    `maven-publish`
}

group = "com.github.JustSomecmd"

// JitPack sets VERSION to the tag it builds
version = System.getenv("VERSION") ?: "dev"

// Winchivist's installer carries Java 17, so the bytecode is for 17
kotlin { jvmToolchain(17) }

java { withSourcesJar() }

ktfmt { kotlinLangStyle() }

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    api(libs.okhttp)

    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}

tasks.test { useJUnitPlatform() }

publishing {
    publications {
        create<MavenPublication>("maven") {
            artifactId = "media-clients-kotlin"
            from(components["java"])
        }
    }
}
