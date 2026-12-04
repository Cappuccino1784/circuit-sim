plugins { `java-library` }

dependencies {
    api(project(":engine"))
    implementation("com.fasterxml.jackson.core:jackson-databind:2.18.2")
}
