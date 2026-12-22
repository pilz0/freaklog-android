// Top-level build file where you can add configuration options common to all sub-projects/modules.
//
// Detekt and Kover are *applied* in `app/build.gradle.kts`; the plugin
// versions are declared here so they're resolvable from the version catalog.
// Security version floors for transitive dependencies pulled by Gradle plugins and
// AndroidX libraries (addresses OSV-Scanner CVEs in build and runtime classpaths).
buildscript {
  configurations.classpath {
    resolutionStrategy.eachDependency {
      val override =
          when ("${requested.group}:${requested.name}") {
            "com.google.guava:guava" ->
                "33.8.0-jre" to "Fix CVE-2026-102554, CVE-2023-2976, CVE-2020-8908"
            "org.apache.commons:commons-lang3" -> "3.22.0" to "Fix CVE-2025-48924"
            "org.apache.httpcomponents:httpclient" -> "4.5.14" to "Fix CVE-2020-13956"
            "org.bitbucket.b_c:jose4j" -> "0.9.7" to "Fix CVE-2024-29371"
            "org.bouncycastle:bc-jdk18on-bom" -> "1.87" to "Align Bouncy Castle BOM with CVE fixes"
            "org.bouncycastle:bcpkix-jdk18on" -> "1.87" to "Fix CVE-2026-5588"
            "org.bouncycastle:bcprov-jdk18on" -> "1.87" to "Fix CVE-2026-8763, CVE-2026-13506"
            "org.bouncycastle:bcutil-jdk18on" ->
                "1.87" to "Align Bouncy Castle util with bcprov/bcpkix 1.87"
            "org.freemarker:freemarker" -> "2.3.35" to "Fix CVE-2026-84939"
            "org.jdom:jdom2" -> "2.0.6.1" to "Fix CVE-2021-33813"
            else -> null
          }
      if (override != null) {
        useVersion(override.first)
        because(override.second)
      }
    }
  }
}

plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.android.library) apply false
  alias(libs.plugins.kotlin.compose) apply false
  alias(libs.plugins.kotlin.serialization) apply false
  alias(libs.plugins.hilt.android) apply false
  alias(libs.plugins.androidx.room) apply false
  alias(libs.plugins.ksp) apply false
  alias(libs.plugins.detekt) apply false
  alias(libs.plugins.kover) apply false
  id("nl.littlerobots.version-catalog-update") version "1.1.2"
}

subprojects {
  configurations.configureEach {
    resolutionStrategy.eachDependency {
      val override =
          when ("${requested.group}:${requested.name}") {
            "com.google.guava:guava" ->
                "33.8.0-jre" to "Fix CVE-2026-102554, CVE-2023-2976, CVE-2020-8908"
            "org.apache.commons:commons-lang3" -> "3.22.0" to "Fix CVE-2025-48924"
            "org.apache.httpcomponents:httpclient" -> "4.5.14" to "Fix CVE-2020-13956"
            "org.bitbucket.b_c:jose4j" -> "0.9.7" to "Fix CVE-2024-29371"
            "org.bouncycastle:bc-jdk18on-bom" -> "1.87" to "Align Bouncy Castle BOM with CVE fixes"
            "org.bouncycastle:bcpkix-jdk18on" -> "1.87" to "Fix CVE-2026-5588"
            "org.bouncycastle:bcprov-jdk18on" -> "1.87" to "Fix CVE-2026-8763, CVE-2026-13506"
            "org.bouncycastle:bcutil-jdk18on" ->
                "1.87" to "Align Bouncy Castle util with bcprov/bcpkix 1.87"
            "org.freemarker:freemarker" -> "2.3.35" to "Fix CVE-2026-84939"
            "org.jdom:jdom2" -> "2.0.6.1" to "Fix CVE-2021-33813"
            else -> null
          }
      if (override != null) {
        useVersion(override.first)
        because(override.second)
      }
    }
  }
}

// Convenience aggregator: `./gradlew detektAll` runs every Kotlin module's
// :detekt task. Useful as the project grows beyond a single :app module.
tasks.register("detektAll") {
  group = "verification"
  description = "Runs Detekt across all Kotlin modules."
  dependsOn(":app:detekt", ":freakquery-android:detekt")
}
