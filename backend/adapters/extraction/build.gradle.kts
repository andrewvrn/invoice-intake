plugins { `java-library` }

dependencies {
    api(project(":backend:application"))
    implementation(libs.spring.boot.starter)
    implementation(libs.tika.core)
    implementation(libs.pdfbox)
}

tasks.test {
    val samples = rootProject.layout.projectDirectory.dir("samples")
    inputs.dir(samples).withPropertyName("samples").withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("samples.dir", samples.asFile.path)
}
