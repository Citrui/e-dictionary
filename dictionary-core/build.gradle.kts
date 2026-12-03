plugins { kotlin("jvm") }
kotlin { jvmToolchain(17) }
dependencies {
    implementation("org.bouncycastle:bcprov-jdk15to18:1.80")
    testImplementation("junit:junit:4.13.2")
}
tasks.test {
    testLogging { events("passed", "skipped", "failed"); showStandardStreams = true }
    environment("DAYWORD_MDX_FIXTURE", System.getenv("DAYWORD_MDX_FIXTURE") ?: "")
}
