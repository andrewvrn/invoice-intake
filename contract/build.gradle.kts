import org.openapitools.generator.gradle.plugin.tasks.GenerateTask

plugins {
    `java-library`
    alias(libs.plugins.openapi.generator)
}

val spec = layout.projectDirectory.file("openapi.yaml")
val generated = layout.buildDirectory.dir("generated/openapi")

openApiValidate {
    inputSpec = spec
    recommend = true
}

val generateServerApi = tasks.named<GenerateTask>("openApiGenerate") {
    dependsOn(tasks.named("openApiValidate"))
    generatorName = "spring"
    inputSpec = spec
    outputDir = generated
    apiPackage = "com.invoiceintake.api"
    modelPackage = "com.invoiceintake.api.model"
    modelNameSuffix = "Dto"
    // Only interfaces and models: no pom.xml, README or ApiUtil.
    globalProperties = mapOf("apis" to "", "models" to "")
    configOptions = mapOf(
        "interfaceOnly" to "true",
        "useSpringBoot4" to "true",
        "useJackson3" to "true",
        "useBeanValidation" to "true",
        "useTags" to "true",
        "skipDefaultInterface" to "true",
        "openApiNullable" to "false",
        "documentationProvider" to "none",
        "hideGenerationTimestamp" to "true",
    )
}

/** The client for the web app. Dates stay strings: a JavaScript Date would shift them by the time zone. */
val generateWebClient = tasks.register<GenerateTask>("generateWebClient") {
    group = "openapi tools"
    dependsOn(tasks.named("openApiValidate"))
    generatorName = "typescript-fetch"
    inputSpec = spec
    outputDir = rootProject.layout.projectDirectory.dir("frontend/src/api/generated")
    cleanupOutput = true
    typeMappings = mapOf("date" to "string", "DateTime" to "string")
    configOptions = mapOf("supportsES6" to "true", "useSingleRequestParameter" to "true", "enumPropertyNaming" to "original")
}

tasks.build { dependsOn(generateWebClient) }

sourceSets.main {
    java.srcDir(generateServerApi.map { generated.get().dir("src/main/java") })
}

// Swagger UI shows this very file, not something derived from annotations.
tasks.processResources {
    from(spec) { into("static") }
}

dependencies {
    api(platform(libs.spring.boot.bom))
    api(libs.spring.context)
    api(libs.spring.web)
    api(libs.jakarta.validation)
    api(libs.jakarta.annotation)
    api(libs.jackson.databind)
}
