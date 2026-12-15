plugins {
    java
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
    // The API's classes only (not its web server, Swagger and so on): the libraries they need are listed below.
    implementation("com.dynastywindow:dynasty-window-api") { isTransitive = false }
    implementation(platform("org.springframework.boot:spring-boot-dependencies:4.2.0"))
    implementation(platform("software.amazon.awssdk:bom:2.61.0"))

    implementation("org.springframework.boot:spring-boot")
    implementation("org.springframework:spring-jdbc")
    implementation("org.springframework:spring-web")
    implementation("tools.jackson.core:jackson-databind")
    implementation("org.yaml:snakeyaml")
    implementation("org.flywaydb:flyway-core")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    implementation("com.amazonaws:aws-lambda-java-core:1.4.1")
    implementation("software.amazon.awssdk:secretsmanager") {
        exclude(group = "software.amazon.awssdk", module = "netty-nio-client")
        exclude(group = "software.amazon.awssdk", module = "apache-client")
        exclude(group = "software.amazon.awssdk", module = "apache5-client")
    }
    implementation("software.amazon.awssdk:url-connection-client")
    runtimeOnly("org.slf4j:slf4j-simple")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.wiremock:wiremock-standalone:3.13.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// Replay the API's recorded Sleeper and FantasyCalc responses in this project's tests too.
sourceSets.test {
    resources.srcDir("../api/src/test/resources")
}

tasks.withType<Test> {
    useJUnitPlatform()
}

tasks.withType<JavaCompile> {
    options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-parameters"))
}

// Lambda's Java zip layout: classes and resources at the root, dependencies under lib/.
val lambdaZip by tasks.registering(Zip::class) {
    group = "build"
    description = "Packages the refresh job as a Lambda deployment zip."
    archiveFileName = "refresh-lambda.zip"
    from(tasks.compileJava)
    from(tasks.processResources)
    into("lib") {
        from(configurations.runtimeClasspath)
    }
}

tasks.build {
    dependsOn(lambdaZip)
}
