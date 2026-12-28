package com.etendoerp.jasper

import java.nio.file.FileVisitOption
import java.nio.file.Files
import java.nio.file.Path
import java.util.stream.Collectors

/**
 * Migrates the reports of some folders to JasperReports 7. All of them are converted in memory and
 * checked first, so that no file is changed when one of them has a problem.
 */
class ReportMigration {
    private static final Set<String> SKIPPED_FOLDERS = ["build", ".git", ".gradle", "node_modules", "WebContent"]

    /** New content of each valid report. */
    final Map<Path, byte[]> converted = new LinkedHashMap<>()
    /** Reason why each invalid report can't be migrated. */
    final Map<Path, String> invalid = new LinkedHashMap<>()
    /** Compiled reports (.jasper) that Jasper 7 can't load. */
    final List<Path> toRecompile = []
    /** Reports that are already in the Jasper 7 format. */
    int alreadyMigrated = 0

    private final ReportConverter converter

    ReportMigration(ReportConverter converter) {
        this.converter = converter
    }

    /** Converts and checks the reports without changing any file. */
    ReportMigration validate(Collection<File> folders) {
        findFiles(folders, ".jrxml").each { validateReport(it) }
        findFiles(folders, ".jasper").each {
            try {
                if (converter.mustBeRecompiled(Files.readAllBytes(it))) {
                    toRecompile.add(it)
                }
            } catch (Exception | LinkageError e) {
                invalid[it] = "Jasper 7 can't load it: ${e.message ?: e}".toString()
            }
        }
        return this
    }

    private void validateReport(Path report) {
        try {
            byte[] source = Files.readAllBytes(report)
            if (!ReportConverter.isOldFormat(source)) {
                alreadyMigrated++
                return
            }
            byte[] result = converter.convert(source)
            if (!Files.isWritable(report)) {
                throw new IllegalStateException("The file is read-only")
            }
            converted[report] = result
        } catch (Exception | LinkageError e) {
            invalid[report] = (e.message ?: e.toString())
        }
    }

    /** Writes the valid reports. */
    void write() {
        converted.each { report, content -> Files.write(report, content) }
    }

    private static List<Path> findFiles(Collection<File> folders, String extension) {
        return folders.collectMany { folder ->
            Path base = folder.toPath()
            def files = Files.walk(base, FileVisitOption.FOLLOW_LINKS)
            try {
                return files.filter { it.toString().endsWith(extension) && Files.isRegularFile(it) }
                        .filter { file -> !base.relativize(file).any { SKIPPED_FOLDERS.contains(it.toString()) } }
                        .sorted()
                        .collect(Collectors.toList())
            } finally {
                files.close()
            }
        }
    }
}
