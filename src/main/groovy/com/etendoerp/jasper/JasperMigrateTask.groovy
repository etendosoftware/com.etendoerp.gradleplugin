package com.etendoerp.jasper

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.options.Option

/** Validates the reports of the modules and, if all of them are valid, migrates them to JasperReports 7. */
class JasperMigrateTask extends DefaultTask {
    @Internal
    boolean check = false
    @Internal
    boolean skipInvalid = false

    @Option(option = "check", description = "Only validate the reports, without changing them.")
    void setCheck(boolean check) {
        this.check = check
    }

    @Option(option = "skip-invalid", description = "Migrate the valid reports and leave the invalid ones as they are.")
    void setSkipInvalid(boolean skipInvalid) {
        this.skipInvalid = skipInvalid
    }

    @TaskAction
    void migrate() {
        List<File> folders = JasperMigrationLoader.findFolders(project)

        new ReportConverter(JasperMigrationLoader.jasper6Jars(project), JasperMigrationLoader.jasper7Jars(project)).withCloseable { converter ->
            ReportMigration migration = new ReportMigration(converter).validate(folders)
            boolean write = !check && (migration.invalid.isEmpty() || skipInvalid)
            if (write) {
                migration.write()
            }
            printSummary(migration, write)

            if (!migration.invalid.isEmpty() && !skipInvalid) {
                throw new GradleException("${migration.invalid.size()} report(s) can't be migrated, see INVALID above. " +
                        "No file was changed. Fix them, or migrate only the others with --skip-invalid.")
            }
        }
    }

    protected void printSummary(ReportMigration migration, boolean migrated) {
        def path = { project.rootDir.toPath().relativize(it) }
        migration.converted.keySet().each { logger.lifecycle("${migrated ? 'MIGRATED ' : 'VALID    '} ${path(it)}") }
        migration.toRecompile.each {
            logger.lifecycle("RECOMPILE ${path(it)}: made with an older Jasper. Compile its .jrxml again, or delete it if it isn't used")
        }
        migration.invalid.each { file, reason -> logger.error("INVALID   ${path(file)}: ${reason}") }
        logger.lifecycle("Reports: ${migration.converted.size()} ${migrated ? 'migrated' : 'to migrate'}, " +
                "${migration.alreadyMigrated} already in the JasperReports 7 format, " +
                "${migration.invalid.size()} invalid, ${migration.toRecompile.size()} to recompile")
    }
}
