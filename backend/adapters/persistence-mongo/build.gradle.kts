plugins { `java-library` }

dependencies {
    api(project(":backend:application"))
    implementation(libs.spring.boot.starter.data.mongodb)
}
