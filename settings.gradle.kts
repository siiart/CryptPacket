pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/")
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "cryptpacket"

include("core")
include("velocity")
include("fabric:common")
include("integration:client")
include("spikes:fabric")
