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
include("spikes:velocity")
include("spikes:client")
include("spikes:fabric")
