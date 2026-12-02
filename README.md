# media-clients-kotlin

The API clients and models Tubedroid (the Android app, `JustSomecmd/findroid`, branch `custom`) and Winchivist (the Windows app) share, in plain Kotlin on the JVM:

- `dev.jdtech.jellyfin.jrwi`: the JRWI archiver's API (`JrwiApi`) and its objects.
- `dev.jdtech.jellyfin.tubearchivist`: TubeArchivist's API (`TaApi`), its objects, playlists and the playlist resume places both apps share (`TaPlaylistSessionSync`).
- `dev.jdtech.jellyfin.coordinator`: the media coordinator's API (`CoordinatorApi`), following its contract (`claude/coordinator-contract.md`).

The packages keep the names they had as modules in both apps, so moving an app over changes no imports.

Planned and tracked in `claude/coordinator-plan.md` in the Multimedia Server project. The Tubedroid chat writes this library; the Winchivist chat asks for changes in the project docs.

## Using it

Releases are git tags, built by [JitPack](https://jitpack.io/#JustSomecmd/media-clients-kotlin) on request, so no token is needed. A release is made by raising `version` in `gradle.properties` on `main`, with a line in `CHANGELOG.md`: the Release workflow builds, tests and tags it.

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        maven("https://jitpack.io") { content { includeGroup("com.github.JustSomecmd") } }
    }
}

// build.gradle.kts
dependencies {
    implementation("com.github.JustSomecmd:media-clients-kotlin:0.2.0")
}
```

It brings OkHttp and kotlinx-serialization-json as `api` dependencies, and okhttp-sse for the coordinator's stream.

## Building

- Java 17 bytecode, as Winchivist's installer carries Java 17.
- Kotlin, OkHttp, kotlinx-serialization and coroutines are kept at the versions both apps use (`gradle/libs.versions.toml`). Raise one only when both apps can take it.
- `./gradlew build` builds and runs the tests; `./gradlew ktfmtFormat` formats (Kotlin lang style, as in findroid). GitHub Actions runs both on every push.

## License

GPL-3.0, as the code comes from findroid.
