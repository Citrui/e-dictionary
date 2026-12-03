pluginManagement { repositories { gradlePluginPortal(); mavenCentral() }; plugins { kotlin("jvm") version "2.1.20" } }
dependencyResolutionManagement { repositories { mavenCentral() } }
rootProject.name = "DaywordDictionaryVerification"
include(":dictionary-core")
project(":dictionary-core").projectDir = file("../dictionary-core")
