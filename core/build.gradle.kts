plugins {
    `java-library`
    id("com.gradleup.shadow") version "9.6.1"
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

// Libraries copied into the core jar. Deliberately not "implementation": consumers must not also get the originals.
val shaded: Configuration by configurations.creating
configurations.compileOnly { extendsFrom(shaded) }
configurations.testImplementation { extendsFrom(shaded) }

dependencies {
    // ML-KEM (FIPS 203); Java 21 has none. Only the classes used end up in the jar, relocated (see shadowJar).
    shaded("org.bouncycastle:bcprov-jdk18on:1.87")

    compileOnly("io.netty:netty-codec:4.1.141.Final")
    compileOnly("io.netty:netty-transport:4.1.141.Final")

    testImplementation("io.netty:netty-codec:4.1.141.Final")
    testImplementation("io.netty:netty-transport:4.1.141.Final")
    testImplementation("com.google.code.gson:gson:2.15.0")
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// Java 17 is the oldest runtime supported, so that the Bukkit plugin loads on servers before 1.20.5 (they run on 17).
tasks.compileJava {
    options.release = 17
}

tasks.compileTestJava {
    options.release = 21
}

tasks.test {
    useJUnitPlatform()
}

// The cross-check against the JDK's ML-KEM needs Java 24 or newer.
val testJdk25 = tasks.register<Test>("testJdk25") {
    useJUnitPlatform()
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) }
    filter { includeTestsMatching("*JdkInteropTest") }
}

// The same tests against the jar that ships, where BouncyCastle is relocated and minimized.
val shadedTest = tasks.register<Test>("shadedTest") {
    useJUnitPlatform()
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = files(tasks.shadowJar) + sourceSets.test.get().output +
            configurations.testRuntimeClasspath.get().filter { !it.name.startsWith("bcprov") }
}

tasks.check {
    dependsOn(testJdk25, shadedTest)
}

// The jar other modules and the distributed plugins use: core plus the needed BouncyCastle classes under our own
// package, so it cannot clash with the copy another plugin or mod brings.
tasks.jar {
    archiveClassifier = "plain"
}

tasks.shadowJar {
    archiveClassifier = ""
    configurations = listOf(shaded)
    relocate("org.bouncycastle", "io.github.siiart.cryptpacket.shaded.bouncycastle")
    minimize()
    exclude("META-INF/versions/**", "META-INF/services/**", "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA",
            "module-info.class")
}

configurations {
    named("apiElements") {
        outgoing.artifacts.clear()
        outgoing.variants.clear()
        outgoing.artifact(tasks.shadowJar)
    }
    named("runtimeElements") {
        outgoing.artifacts.clear()
        outgoing.variants.clear()
        outgoing.artifact(tasks.shadowJar)
    }
}

tasks.assemble {
    dependsOn(tasks.shadowJar)
}
