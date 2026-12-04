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

    // 1.21 is the oldest API with ProxyServer.Unsafe#setFrontendChannelInitializer.
    compileOnly("net.md-5:bungeecord-api:1.21-R0.4")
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

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("bungee.yml") {
        expand("version" to project.version)
    }
}

tasks.test {
    useJUnitPlatform()
}

tasks.jar {
    archiveBaseName = "cryptpacket-bungee"
    dependsOn(configurations.runtimeClasspath)
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from({
        configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) }
    })
    from(rootProject.files("LICENSE", "THIRD-PARTY-NOTICES.md")) { into("META-INF") }
}
