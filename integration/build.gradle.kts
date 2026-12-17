plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(21) }

dependencies {
    api(project(":core"))
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.junit)
}

tasks.test {
    // SecretServiceLiveTest runs only when this is set; changing it must re-run the tests.
    inputs.property("secretServiceTest", providers.environmentVariable("AMBULANDO_SECRET_SERVICE_TEST").orElse(""))
}
