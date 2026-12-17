plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(21) }

dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.junit)
}

// Build identity comes from the single version source in gradle.properties plus
// the Git commit of the checkout being built. Nothing here is hand-edited.
val ambulandoVersion = providers.gradleProperty("ambulando.version")
val ambulandoBuild = providers.gradleProperty("ambulando.build")
val gitCommit = providers.exec {
    commandLine("git", "rev-parse", "--short=12", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim().ifEmpty { "unknown" } }
val gitDirty = providers.exec {
    commandLine("git", "status", "--porcelain", "--untracked-files=no")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.isNotBlank().toString() }

val generateBuildInfo = tasks.register("generateBuildInfo") {
    val out = layout.buildDirectory.dir("generated/build-info")
    inputs.property("version", ambulandoVersion)
    inputs.property("build", ambulandoBuild)
    inputs.property("commit", gitCommit)
    inputs.property("dirty", gitDirty)
    outputs.dir(out)
    doLast {
        val file = out.get().file("ambulando-build.properties").asFile
        file.parentFile.mkdirs()
        file.writeText(
            buildString {
                appendLine("version=${inputs.properties["version"]}")
                appendLine("build=${inputs.properties["build"]}")
                appendLine("commit=${inputs.properties["commit"]}")
                appendLine("dirty=${inputs.properties["dirty"]}")
            },
        )
    }
}

sourceSets.main { resources.srcDir(generateBuildInfo) }
