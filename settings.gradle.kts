pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

// Android `core`, read-only at the commit pinned in gradle/android-core.properties.
// The script extracts that commit into ignored build/android-core/<commit>/ and
// prints the directory; it never writes into an Android checkout. See
// docs/android-core-reuse.md.
val androidCoreSnapshot: File = providers.exec {
    commandLine("sh", "scripts/android-core-snapshot.sh")
    environment("AMBULANDO_ANDROID_REPO", providers.environmentVariable("AMBULANDO_ANDROID_REPO").getOrElse(""))
}.standardOutput.asText.get().trim().lines().last().let(::File)

/** The [versions] table of Android's own catalog at the pin. */
val androidVersions: Map<String, String> = run {
    var inVersions = false
    val out = LinkedHashMap<String, String>()
    androidCoreSnapshot.resolve("gradle/libs.versions.toml").readLines().forEach { raw ->
        val line = raw.substringBefore('#').trim()
        when {
            line.startsWith("[") -> inVersions = line == "[versions]"
            inVersions && "=" in line -> {
                val key = line.substringBefore("=").trim()
                val value = line.substringAfter("=").trim().removeSurrounding("\"")
                out[key] = value
            }
        }
    }
    out
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        google()
    }
    versionCatalogs {
        create("libs") {
            from(files("gradle/linux.versions.toml"))
            // Every library Linux shares with Android `core` takes Android's
            // version at the pin, so both clients run the same code.
            listOf("kotlin", "coroutines", "serialization", "okhttp", "secp256k1", "bouncycastle", "androidxSqlite", "junit")
                .forEach { key -> version(key, androidVersions[key] ?: error("Android catalog at the pin has no version '$key'")) }
        }
    }
}

rootProject.name = "ambulando-linux"

include(":android-core", ":core", ":integration", ":desktop")
project(":android-core").projectDir = androidCoreSnapshot.resolve("core")

// Android `core`'s own suite (about 1,850 tests, several minutes, 3 GB heap) runs
// when asked for with -Pambulando.androidCoreTests=true, as the pin check in
// docs/build-and-test.md does. Ordinary builds and install.sh skip it.
val runAndroidCoreTests = providers.gradleProperty("ambulando.androidCoreTests").map { it == "true" }.getOrElse(false)
gradle.beforeProject {
    if (path == ":android-core") {
        tasks.withType<Test>().configureEach {
            enabled = runAndroidCoreTests
            maxHeapSize = "3g"
        }
        // Without the suite, its test sources are not compiled either.
        tasks.matching { it.name in setOf("compileTestKotlin", "compileTestJava", "processTestResources", "testClasses") }
            .configureEach { enabled = runAndroidCoreTests }
    }
}
