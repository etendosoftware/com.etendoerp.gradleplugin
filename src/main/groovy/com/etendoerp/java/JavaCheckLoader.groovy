package com.etendoerp.java

import com.etendoerp.EtendoPluginExtension
import com.etendoerp.core.CoreMetadata
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.util.GradleVersion

/**
 * Stops the build when Java or Gradle is too old for the core that is built.
 * The plugin also builds the versions before Etendo 27, which run on Java 17.
 */
class JavaCheckLoader {

    static final String TASK_NAME = "checkJavaVersion"
    static final int JAVA_25_CORE = 27
    static final String MIN_JAVA = "17"
    static final String MIN_JAVA_27 = "25.0.5"
    static final String MIN_GRADLE_27 = "9.1.0"
    static final String CORE_MODULE_FILE = "src-db/database/sourcedata/AD_MODULE.xml"

    static load(Project project) {
        project.tasks.register(TASK_NAME) {
            group = 'verification'
            description = 'Verifies that the current Java and Gradle versions can build the Etendo core of the project'

            doLast {
                def core = coreMajorVersion(project)
                check(core, Runtime.version(), GradleVersion.current())
                project.logger.info("Detected Java version: ${Runtime.version()}, core: ${core ?: 'unknown'}")
            }
        }
    }

    /**
     * Major version of the core: from its own files (sources, or extracted core JAR), or else from the version
     * declared in build.gradle. Null when it is not known.
     */
    static Integer coreMajorVersion(Project project) {
        def coreFile = [project.rootDir, new File(project.buildDir, "etendo")]
                .collect { new File(it, CORE_MODULE_FILE) }.find { it.exists() }
        def version = coreFile ? (coreFile.text =~ /<!--0-->\s*<VERSION><!\[CDATA\[([^\]]+)/).with { it.find() ? it.group(1) : null } : null
        version = version ?: CoreMetadata.getCoreDependency(project)?.version ?:
                project.extensions.findByType(EtendoPluginExtension)?.coreVersion
        // In a range such as [26.4.0,27.1.0) the first number is the lowest version accepted
        def major = version =~ /\d+/
        return major.find() ? major.group().toInteger() : null
    }

    static void check(Integer coreMajor, Runtime.Version java, GradleVersion gradle) {
        if (coreMajor != null && coreMajor >= JAVA_25_CORE) {
            checkGradle27(gradle)
            checkJava27(java)
        } else {
            checkJava(java)
        }
    }

    private static boolean isOlder(Runtime.Version version, String minimum) {
        return version.compareToIgnoreOptional(Runtime.Version.parse(minimum)) < 0
    }

    private static void checkJava(Runtime.Version version) {
        if (isOlder(version, MIN_JAVA)) {
            throw new GradleException("""
            |--------------------------------------------------
            | ERROR: Incompatible Java Version
            |--------------------------------------------------
            | The detected Java version (${version}) does not meet the minimum requirement.
            | **Java 17 or higher is required** to build Etendo.
            |
            | How to fix this?
            | 1. Check your current Java version by running: java -version
            | 2. Use a version manager like SDKMAN! (https://sdkman.io/)
            |    to manage multiple Java versions easily.
            | 3. Update your JAVA_HOME environment variable to point to the new version.
            | 4. Download and install Java 17 (or higher) from:
            |    - https://adoptium.net/ (recommended)
            |    - Or from Oracle's official site: https://www.oracle.com/java/
            |--------------------------------------------------
            """.stripMargin())
        }
    }

    private static void checkJava27(Runtime.Version version) {
        if (!isOlder(version, MIN_JAVA_27)) {
            return
        }
        throw new GradleException("""
            |--------------------------------------------------
            | ERROR: Incompatible Java version
            |--------------------------------------------------
            | The Java version that runs Gradle (${version}) is not supported.
            | Java ${MIN_JAVA_27} or higher is required to build Etendo 27.
            |
            | How to fix this?
            | 1. Check the Java version that Gradle uses: ./gradlew --version
            | 2. Install Java 25 (Eclipse Temurin recommended): https://adoptium.net/
            | 3. Point JAVA_HOME to it, or set org.gradle.java.home in gradle.properties.
            | 4. Run Tomcat on the same Java version.
            |
            | Etendo 27 migration guide: section S4.
            |--------------------------------------------------
        """.stripMargin())
    }

    private static void checkGradle27(GradleVersion version) {
        if (version >= GradleVersion.version(MIN_GRADLE_27)) {
            return
        }
        throw new GradleException("""
            |--------------------------------------------------
            | ERROR: Incompatible Gradle version
            |--------------------------------------------------
            | The Gradle version (${version.version}) is not supported.
            | Gradle ${MIN_GRADLE_27} or higher is required to build Etendo 27.
            |
            | How to fix this?
            | Set distributionUrl in gradle/wrapper/gradle-wrapper.properties to
            | https\\://services.gradle.org/distributions/gradle-9.9.4-bin.zip
            |
            | Etendo 27 migration guide: section M5.
            |--------------------------------------------------
        """.stripMargin())
    }

}
