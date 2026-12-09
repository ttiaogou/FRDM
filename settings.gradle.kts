pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "FRDM"
include(":gesture", ":accessibility", ":observation", ":runtime", ":input", ":message", ":ai", ":conversation", ":transactions", ":app", ":ocr-plugin-api", ":ocr-plugin", ":ocr")
include(":private-messages")
project(":private-messages").projectDir = file("business/private-messages")
include(":reading")
include(":dynamic-browsing")
project(":dynamic-browsing").projectDir = file("business/dynamic-browsing")

include(":received-greetings")
project(":received-greetings").projectDir = file("business/received-greetings")

include(":nearby-browse")
project(":nearby-browse").projectDir = file("business/nearby-browse")
