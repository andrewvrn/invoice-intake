plugins { `java-library` }

dependencies {
    api(project(":backend:domain"))
    implementation(libs.slf4j.api)
}
