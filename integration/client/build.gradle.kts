plugins {
    application
}

group = "io.github.siiart.cryptpacket"
version = "1.0.0"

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
    mainClass = "io.github.siiart.cryptpacket.integration.client.HeadlessClient"
}
