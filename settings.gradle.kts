pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { System.getenv("MELO_MIRROR")?.let { dir -> maven { url = uri(dir) } }; google(); mavenCentral() } }
rootProject.name = "MeloMusic"
include(":app", ":kit")
