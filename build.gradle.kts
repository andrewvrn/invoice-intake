plugins {
    alias(libs.plugins.spring.boot) apply false
    alias(libs.plugins.openapi.generator) apply false
}

val catalog = libs

subprojects {
    group = "com.invoiceintake"
    version = "0.1.0"

    plugins.withType<JavaPlugin> {
        extensions.configure<JavaPluginExtension> {
            toolchain.languageVersion = JavaLanguageVersion.of(catalog.versions.java.get())
        }
        dependencies {
            // Same managed versions in every module, on every classpath.
            listOf("implementation", "testImplementation", "annotationProcessor").forEach {
                it(platform(catalog.spring.boot.bom))
            }
            "testImplementation"(catalog.junit.jupiter)
            "testImplementation"(catalog.assertj)
            "testRuntimeOnly"(catalog.junit.launcher)
        }
        tasks.withType<JavaCompile>().configureEach {
            options.encoding = "UTF-8"
            options.compilerArgs.add("-parameters")
        }
        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
            testLogging { events("passed", "skipped", "failed") }
        }
    }
}
