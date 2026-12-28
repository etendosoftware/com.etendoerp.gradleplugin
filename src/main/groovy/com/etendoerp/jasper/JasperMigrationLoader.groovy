package com.etendoerp.jasper

import com.etendoerp.publication.PublicationUtils
import org.gradle.api.GradleException
import org.gradle.api.Project

/**
 * Tasks that migrate the reports of the modules to JasperReports 7:
 * <pre>
 * ./gradlew jasper.validate [-Ppkg=module1,module2]
 * ./gradlew jasper.migrate  [-Ppkg=module1,module2] [-PskipInvalid=true]
 * </pre>
 */
class JasperMigrationLoader {
    static final String VALIDATE_TASK = "jasper.validate"
    static final String MIGRATE_TASK = "jasper.migrate"
    static final String TASK_GROUP = "etendo migration"
    static final String MODULES_PROPERTY = PublicationUtils.MODULE_NAME_PROP
    static final String SKIP_INVALID_PROPERTY = "skipInvalid"

    static final String JASPER_6 = "net.sf.jasperreports:jasperreports:6.21.4"
    static final List<String> JASPER_7 = ["", "-charts", "-barcode4j", "-jdt"].collect {
        "net.sf.jasperreports:jasperreports${it}:7.1.1".toString()
    }

    static void load(Project project) {
        project.tasks.register(VALIDATE_TASK) {
            group = TASK_GROUP
            description = "Checks if the reports of the modules can be migrated to JasperReports 7, without changing them. " +
                    "-P${MODULES_PROPERTY}=<module>[,<module>] for some modules."
            doLast { run(project, false) }
        }
        project.tasks.register(MIGRATE_TASK) {
            group = TASK_GROUP
            description = "Validates the reports of the modules and migrates them to JasperReports 7. " +
                    "-P${MODULES_PROPERTY}=<module>[,<module>] for some modules, " +
                    "-P${SKIP_INVALID_PROPERTY}=true to migrate only the valid ones."
            doLast { run(project, true) }
        }
    }

    static void run(Project project, boolean write) {
        List<File> folders = findFolders(project)
        boolean skipInvalid = project.findProperty(SKIP_INVALID_PROPERTY)?.toString() == "true"

        new ReportConverter(jasper6Jars(project), jasper7Jars(project)).withCloseable { converter ->
            ReportMigration migration = new ReportMigration(converter).validate(folders)
            boolean migrate = write && (migration.invalid.isEmpty() || skipInvalid)
            if (migrate) {
                migration.write()
            }
            print(project, migration, migrate)

            if (!migration.invalid.isEmpty() && !skipInvalid) {
                throw new GradleException("${migration.invalid.size()} report(s) can't be migrated, see INVALID above. " +
                        (write ? "No file was changed. Fix them, or migrate only the others with -P${SKIP_INVALID_PROPERTY}=true." : ""))
            }
        }
    }

    private static void print(Project project, ReportMigration migration, boolean migrated) {
        def path = { project.rootDir.toPath().relativize(it) }
        migration.converted.keySet().each { project.logger.lifecycle("${migrated ? 'MIGRATED ' : 'VALID    '} ${path(it)}") }
        migration.toRecompile.each {
            project.logger.lifecycle("RECOMPILE ${path(it)}: made with an older Jasper. Compile its .jrxml again, or delete it if it isn't used")
        }
        migration.invalid.each { file, reason -> project.logger.error("INVALID   ${path(file)}: ${reason}") }
        project.logger.lifecycle("Reports: ${migration.converted.size()} ${migrated ? 'migrated' : 'to migrate'}, " +
                "${migration.alreadyMigrated} already in the JasperReports 7 format, " +
                "${migration.invalid.size()} invalid, ${migration.toRecompile.size()} to recompile")
    }

    /** The folders of the modules in the command line, or the one with all the modules. */
    static List<File> findFolders(Project project) {
        File modules = project.rootProject.file(PublicationUtils.BASE_MODULE_DIR)
        String names = project.findProperty(MODULES_PROPERTY)
        if (names == null) {
            if (!modules.isDirectory()) {
                throw new GradleException("The folder ${modules} doesn't exist")
            }
            return [modules]
        }
        List<String> moduleNames = names.split(",").collect { it.trim() }.findAll { it }
        if (moduleNames.isEmpty()) {
            throw new GradleException("-P${MODULES_PROPERTY} is empty. Write the names of the modules, or remove it to use all of them")
        }
        return moduleNames.collect { name ->
            File folder = [modules, project.rootProject.file("modules_core")]
                    .collect { new File(it, name) }.find { it.isDirectory() }
            if (!folder) {
                throw new GradleException("The module ${name} is not in modules or modules_core")
            }
            return folder
        }
    }

    static Set<File> jasper6Jars(Project project) {
        def jasper = project.dependencies.create(JASPER_6) {
            exclude group: "com.lowagie"
            exclude group: "com.github.librepdf"
        }
        def barcode4j = project.dependencies.create("net.sf.barcode4j:barcode4j:2.1") { transitive = false }
        return project.configurations.detachedConfiguration(jasper, barcode4j).resolve()
    }

    static Set<File> jasper7Jars(Project project) {
        return project.configurations.detachedConfiguration(
                JASPER_7.collect { project.dependencies.create(it) } as org.gradle.api.artifacts.Dependency[]).resolve()
    }
}
