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
    // The API itself, minus its embedded Tomcat: on Lambda, requests arrive as events, not on a socket.
    implementation("com.dynastywindow:dynasty-window-api")
    implementation(platform("org.springframework.boot:spring-boot-dependencies:4.2.0"))
    implementation(platform("software.amazon.awssdk:bom:2.61.0"))

    // Runs the Spring Boot app inside Lambda, translating Function URL events into servlet requests.
    implementation("com.amazonaws.serverless:aws-serverless-java-container-springboot4:3.0.6")
    implementation("jakarta.servlet:jakarta.servlet-api")
    // Lets Spring close and reopen database connections around a SnapStart snapshot (CRaC hooks).
    implementation("org.crac:crac:1.5.0")
    // Compile-time view of what the API uses at runtime (Gradle doesn't expose a dependency's implementation deps).
    implementation("org.springframework.boot:spring-boot")
    implementation("org.springframework:spring-jdbc")
    implementation("org.springframework:spring-web")
    implementation("tools.jackson.core:jackson-databind")
    implementation("org.flywaydb:flyway-core")

    implementation("com.amazonaws:aws-lambda-java-core:1.4.1")
    implementation("software.amazon.awssdk:ssm") {
        exclude(group = "software.amazon.awssdk", module = "netty-nio-client")
        exclude(group = "software.amazon.awssdk", module = "apache-client")
        exclude(group = "software.amazon.awssdk", module = "apache5-client")
    }
    implementation("software.amazon.awssdk:url-connection-client")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.wiremock:wiremock-standalone:3.13.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

configurations.all {
    exclude(group = "org.apache.tomcat.embed")
    exclude(group = "org.springframework.boot", module = "spring-boot-starter-tomcat")
    exclude(group = "org.springframework.boot", module = "spring-boot-tomcat")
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
    description = "Packages the API and refresh job handlers as one Lambda deployment zip."
    archiveFileName = "dynasty-window-lambda.zip"
    from(tasks.compileJava)
    from(tasks.processResources)
    into("lib") {
        from(configurations.runtimeClasspath)
    }
}

tasks.build {
    dependsOn(lambdaZip)
}
