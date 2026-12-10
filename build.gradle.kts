plugins {
    application
}

java {
    toolchain { languageVersion = JavaLanguageVersion.of(25) }
}

repositories { mavenCentral() }

dependencies {
    implementation("info.picocli:picocli:4.7.7")
    implementation("com.fasterxml.jackson.core:jackson-databind:2.20.1")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass = "dev.dtxconv.cli.Main"
    applicationName = "dtxconv"
    applicationDefaultJvmArgs = listOf("-Xmx4g", "--enable-native-access=ALL-UNNAMED")
}

tasks.test {
    useJUnitPlatform()
}
