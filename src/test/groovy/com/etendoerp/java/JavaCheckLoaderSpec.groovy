package com.etendoerp.java

import com.etendoerp.EtendoPluginExtension
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.testfixtures.ProjectBuilder
import org.gradle.util.GradleVersion
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll

class JavaCheckLoaderSpec extends Specification {

    @TempDir File root

    @Unroll
    def "core #core builds with Java #java and Gradle #gradle"() {
        when:
        JavaCheckLoader.check(core, Runtime.Version.parse(java), GradleVersion.version(gradle))

        then:
        noExceptionThrown()

        where:
        core | java             | gradle
        26   | "17"             | "8.12.1"
        26   | "17.0.13"        | "9.9.4"
        26   | "21.0.9"         | "9.9.4"
        25   | "17.0.13"        | "8.12.1"
        null | "17.0.13"        | "9.9.4"
        27   | "25.0.5"         | "9.1.0"
        27   | "25.0.5.1+2-LTS" | "9.9.4"
        27   | "26-ea+3"        | "9.9.4"
        28   | "25.0.6"         | "9.9.4"
    }

    @Unroll
    def "core #core does not build with Java #java and Gradle #gradle"() {
        when:
        JavaCheckLoader.check(core, Runtime.Version.parse(java), GradleVersion.version(gradle))

        then:
        def e = thrown(GradleException)
        e.message.contains(message)

        where:
        core | java      | gradle   || message
        26   | "11.0.20" | "8.12.1" || "Java 17 or higher is required"
        null | "11.0.20" | "9.9.4"  || "Java 17 or higher is required"
        27   | "17.0.13" | "9.9.4"  || "Java 25.0.5 or higher is required"
        27   | "25.0.4"  | "9.9.4"  || "Java 25.0.5 or higher is required"
        27   | "25.0.5"  | "9.0.0"  || "Gradle 9.1.0 or higher is required"
        27   | "17.0.13" | "8.12.1" || "Gradle 9.1.0 or higher is required"
    }

    @Unroll
    def "reads core #version from the #place"() {
        given:
        def project = project("[22.1.0,)")
        coreFiles(new File(root, dir), version)

        expect:
        JavaCheckLoader.coreMajorVersion(project) == major

        where:
        place         | dir            | version  || major
        "sources"     | "."            | "26.4.0" || 26
        "sources"     | "."            | "27.1.0" || 27
        "core JAR"    | "build/etendo" | "26.4.0" || 26
        "core JAR"    | "build/etendo" | "27.1.0" || 27
    }

    @Unroll
    def "without core files, coreVersion '#declared' means core #major"() {
        expect:
        JavaCheckLoader.coreMajorVersion(project(declared)) == major

        where:
        declared          || major
        "[26.4.0,27.1.0)" || 26
        "[27.1.0,27.2.0)" || 27
        "27.1.0"          || 27
        "[22.1.0,)"       || 22
        "latest.release"  || null
        null              || null
    }

    private Project project(String coreVersion) {
        def project = ProjectBuilder.builder().withProjectDir(root).build()
        project.extensions.create('etendo', EtendoPluginExtension).coreVersion = coreVersion
        return project
    }

    // Another module comes first, as in the real file
    private static void coreFiles(File dir, String version) {
        def file = new File(dir, "src-db/database/sourcedata/AD_MODULE.xml")
        file.parentFile.mkdirs()
        file.text = """<?xml version='1.0' encoding='UTF-8'?>
<data>
<!--0138E7--><AD_MODULE>
<!--0138E7-->  <VERSION><![CDATA[3.0.0]]></VERSION>
<!--0138E7--></AD_MODULE>
<!--0--><AD_MODULE>
<!--0-->  <AD_MODULE_ID><![CDATA[0]]></AD_MODULE_ID>
<!--0-->  <VERSION><![CDATA[${version}]]></VERSION>
<!--0--></AD_MODULE>
</data>
"""
    }
}
