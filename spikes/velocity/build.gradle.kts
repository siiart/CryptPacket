plugins {
    `java-library`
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
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    implementation(project(":core"))

    compileOnly("com.velocitypowered:velocity-api:3.5.1")
    annotationProcessor("com.velocitypowered:velocity-api:3.5.1")
    compileOnly("io.netty:netty-codec:4.1.141.Final")
    compileOnly("io.netty:netty-transport:4.1.141.Final")
}

tasks.withType<JavaCompile> {
    options.release = 21
}

tasks.jar {
    dependsOn(configurations.runtimeClasspath)
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from({
        configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) }
    })
}
