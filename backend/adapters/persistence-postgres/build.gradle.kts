plugins { `java-library` }

dependencies {
    api(project(":backend:application"))
    implementation(libs.spring.boot.starter.data.jdbc)
    implementation(libs.spring.boot.starter.flyway)
    implementation(libs.jackson.databind)
    implementation(libs.postgresql)
    runtimeOnly(libs.flyway.postgresql)
}
