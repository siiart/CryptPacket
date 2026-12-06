plugins {
    `java-library`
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
    api(project(":core"))

    // Only TomlConfig (Velocity and Fabric) uses it; those platforms bundle it.
    compileOnly("com.electronwill.night-config:toml:3.9.0")
    compileOnly("io.netty:netty-codec:4.1.141.Final")
    compileOnly("io.netty:netty-transport:4.1.141.Final")

    testImplementation("com.electronwill.night-config:toml:3.9.0")
    testImplementation("io.netty:netty-codec:4.1.141.Final")
    testImplementation("io.netty:netty-codec-haproxy:4.1.141.Final")
    testImplementation("io.netty:netty-transport:4.1.141.Final")
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.compileJava {
    options.release = 17
}

tasks.compileTestJava {
    options.release = 21
}

tasks.test {
    useJUnitPlatform()
}
