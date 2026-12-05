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
}

dependencies {
    api(project(":core"))

    compileOnly("io.netty:netty-codec:4.1.141.Final")
    compileOnly("io.netty:netty-transport:4.1.141.Final")

    testImplementation("io.netty:netty-codec:4.1.141.Final")
    testImplementation("io.netty:netty-codec-haproxy:4.1.141.Final")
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
