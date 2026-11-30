plugins {
    application
}

group = "dev.cryptpacket"
version = "0.0.0-spike"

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
    mainClass = "dev.cryptpacket.spike.client.HeadlessClient"
}
