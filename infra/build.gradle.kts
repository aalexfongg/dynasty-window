plugins {
    application
}

group = "com.dynastywindow"
version = "0.1.0-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("software.amazon.awscdk:aws-cdk-lib:2.279.0")
    implementation("software.constructs:constructs:10.8.1")

    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.assertj:assertj-core:3.27.7")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass = "com.dynastywindow.infra.DynastyWindowApp"
}

tasks.withType<Test> {
    useJUnitPlatform()
    // Synthesizing runs the CDK's bundled Node.js code (jsii); give it room.
    maxHeapSize = "1g"
}

tasks.withType<JavaCompile> {
    options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-parameters"))
}
