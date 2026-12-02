// API clients and models shared by Tubedroid (Android) and Winchivist (Compose for Desktop):
// the JRWI archiver's, TubeArchivist's and the media coordinator's.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktfmt)
    `java-library`
    `maven-publish`
}

group = "com.github.JustSomecmd"

// The version is in gradle.properties; changing it on main tags a release

// Winchivist's installer carries Java 17, so the bytecode is for 17
kotlin { jvmToolchain(17) }

java { withSourcesJar() }

ktfmt { kotlinLangStyle() }

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    api(libs.okhttp)
    // The coordinator's live stream
    implementation(libs.okhttp.sse)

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
