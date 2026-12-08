pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "FRDM"
include(":gesture", ":accessibility", ":observation", ":runtime", ":input", ":message", ":ai", ":conversation", ":app", ":ocr-plugin-api", ":ocr-plugin", ":ocr")
