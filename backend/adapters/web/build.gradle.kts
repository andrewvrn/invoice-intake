plugins { `java-library` }

dependencies {
    api(project(":backend:application"))
    implementation(project(":contract"))
    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.spring.security.core)
}
