// Applies the CycloneDX Gradle plugin without changing the project's build files, for the SBOM attached
// to each release. Used by the generate-sbom action, which passes the component name in STREAM_SBOM_NAME:
//   ./gradlew cyclonedxBom --init-script sbom.init.gradle.kts --no-configuration-cache
// writes build/reports/cyclonedx/bom.json.
import org.cyclonedx.gradle.CyclonedxAggregateTask
import org.cyclonedx.gradle.CyclonedxDirectTask
import org.cyclonedx.gradle.CyclonedxPlugin

initscript {
    repositories {
        gradlePluginPortal()
    }
    dependencies {
        classpath("org.cyclonedx.bom:org.cyclonedx.bom.gradle.plugin:3.6.1")
    }
}

rootProject {
    val projectName = name
    apply<CyclonedxPlugin>()

    allprojects {
        val module = this
        tasks.named<CyclonedxDirectTask>("cyclonedxDirectBom") {
            // Only the published modules: samples, tests, benchmarks and metrics modules publish nothing.
            enabled = module.plugins.hasPlugin("maven-publish")
            // What a published module ships, without its test classpaths and the build tooling.
            includeConfigs = listOf("releaseRuntimeClasspath", "runtimeClasspath")
            // A dependency that does not resolve fails the task instead of going missing from the SBOM.
            failOnUnresolvedDependencies = true
            // Licenses and links copied from the dependencies' POMs are left out: some POMs carry malformed URLs,
            // such as https://github.com:ethlo/itu, which make the document fail CycloneDX schema validation.
            includeMetadataResolution = false
            xmlOutput.unsetConvention()
        }
    }

    tasks.named<CyclonedxAggregateTask>("cyclonedxBom") {
        componentGroup = "io.getstream"
        componentName = System.getenv("STREAM_SBOM_NAME")?.takeIf { it.isNotBlank() } ?: projectName
        xmlOutput.unsetConvention()
    }
}
