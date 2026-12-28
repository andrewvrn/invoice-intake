plugins {
    java
    alias(libs.plugins.spring.boot)
}

dependencies {
    implementation(project(":backend:adapters:web"))
    implementation(project(":backend:adapters:persistence-postgres"))
    implementation(project(":backend:adapters:persistence-mongo"))
    implementation(project(":backend:adapters:storage-fs"))
    implementation(project(":backend:adapters:extraction"))
    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.security.resource.server)
    implementation(libs.spring.boot.starter.actuator)
    implementation(libs.springdoc.swagger.ui)
    runtimeOnly(libs.micrometer.prometheus)
    runtimeOnly(project(":contract")) // static/openapi.yaml for Swagger UI

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.boot.starter.webmvc.test)
    testImplementation(libs.spring.boot.starter.security.resource.server.test)
    testImplementation(libs.spring.boot.micrometer.metrics.test)
    testImplementation(libs.spring.boot.testcontainers)
    testImplementation(libs.spring.boot.starter.data.jdbc)
    testImplementation(libs.spring.boot.starter.data.mongodb)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.testcontainers.mongodb)
}

tasks.test {
    val samples = rootProject.layout.projectDirectory.dir("samples")
    inputs.dir(samples).withPropertyName("samples").withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("samples.dir", samples.asFile.path)
}
