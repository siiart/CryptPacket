plugins {
    application
}

group = "dev.cryptpacket"
version = "0.1.0-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":core"))
}

tasks.withType<JavaCompile> {
    options.release = 21
}

application {
    mainClass = "dev.cryptpacket.integration.client.HeadlessClient"
}
