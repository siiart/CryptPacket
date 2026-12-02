plugins {
    `java-library`
}

group = "io.github.siiart.cryptpacket"
version = "0.1.0"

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
    implementation(project(":server"))
    implementation(project(":core"))
    implementation("com.electronwill.night-config:toml:3.9.0")

    compileOnly("com.velocitypowered:velocity-api:3.5.1")
    annotationProcessor("com.velocitypowered:velocity-api:3.5.1")
    compileOnly("io.netty:netty-codec:4.1.141.Final")
    compileOnly("io.netty:netty-transport:4.1.141.Final")

    testImplementation("io.netty:netty-codec:4.1.141.Final")
    testImplementation("io.netty:netty-transport:4.1.141.Final")
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile> {
    options.release = 21
}

tasks.test {
    useJUnitPlatform()
}

tasks.jar {
    archiveBaseName = "cryptpacket-velocity"
    dependsOn(configurations.runtimeClasspath)
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from({
        configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) }
    })
    from(rootProject.files("LICENSE", "THIRD-PARTY-NOTICES.md")) { into("META-INF") }
}
