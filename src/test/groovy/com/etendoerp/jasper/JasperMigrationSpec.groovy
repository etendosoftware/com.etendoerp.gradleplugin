package com.etendoerp.jasper

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.testfixtures.ProjectBuilder
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll

import java.nio.charset.StandardCharsets

class JasperMigrationSpec extends Specification {
    static final File REPORTS = new File("src/test/resources/jasper")

    // Shared by all the test projects, so that the Jasper libraries are downloaded once
    static final File GRADLE_HOME = new File("build/jasper-gradle-home").absoluteFile

    @TempDir File root
    @Shared Set<File> jasper6Jars
    @Shared Set<File> jasper7Jars
    @Shared ReportConverter converter

    def setupSpec() {
        Project project = ProjectBuilder.builder().withGradleUserHomeDir(GRADLE_HOME).build()
        project.repositories.mavenCentral()
        jasper6Jars = JasperMigrationLoader.jasper6Jars(project)
        jasper7Jars = JasperMigrationLoader.jasper7Jars(project)
        converter = new ReportConverter(jasper6Jars, jasper7Jars)
    }

    def cleanupSpec() {
        converter?.close()
    }

    // The "after" files were converted with Jaspersoft Studio 7 (etendo_core 2265eb53)
    @Unroll
    def "converts #name as Jaspersoft Studio does"() {
        given:
        def jasper7 = new JasperLibrary(jasper7Jars)
        def studio = jasper7.write(jasper7.load(new File(REPORTS, "after/${name}.jrxml").bytes))

        expect:
        normalize(text(converter.convert(before(name)))).replace(' stretchType="NoStretch"', '') ==
                normalize(studio).replaceFirst(' language="java"', '')

        cleanup:
        jasper7.close()

        where:
        name << ["ReportSalesPartnerProduct_srpt", "ReportRegisterByVatJR", "RptFIN_PaymentLines",
                 "CashflowForecastLines", "RptC_Invoice_new", "ReportGeneralLedger"]
    }

    def "writes the border widths that came from the style"() {
        when:
        def report = text(converter.convert(before("CashflowForecastLines")))

        then:
        report.contains('<leftPen lineWidth="1.0" lineColor="#959595"/>')
        !report.contains('<leftPen lineColor=')
    }

    def "keeps barcodes and non ASCII text"() {
        given:
        def source = text(before("RptFIN_PaymentLines")).replace("Justification", "Año ñ € ç")

        expect:
        text(converter.convert(before("PNLocatorLabel"))).contains('kind="barcode4j:Code39"')
        text(converter.convert(source.getBytes(StandardCharsets.UTF_8))).contains("Año ñ € ç")
    }

    def "migrates the reports of the modules and is safe to run again"() {
        given:
        def report = module("com.my.module", "RptFIN_PaymentLines")
        def built = copy(before("RptFIN_PaymentLines"), "modules/com.my.module/build/copy.jrxml")

        when:
        execute()

        then:
        !ReportConverter.isOldFormat(report.bytes)
        ReportConverter.isOldFormat(built.bytes)

        when:
        def migrated = report.bytes
        execute()

        then:
        report.bytes == migrated
    }

    def "with --check the reports are validated but not changed"() {
        given:
        def report = module("com.my.module", "RptFIN_PaymentLines")

        when:
        execute(check: true)

        then:
        report.bytes == before("RptFIN_PaymentLines")
    }

    @Unroll
    def "changes no report if one is invalid: #problem"() {
        given:
        def valid = module("com.my.module", "RptFIN_PaymentLines")
        def invalid = copy(text(before("RptFIN_PaymentLines")).replace(from, to).getBytes(StandardCharsets.UTF_8),
                "modules/com.my.other/src/Invalid.jrxml")
        def original = invalid.bytes
        assert original != before("RptFIN_PaymentLines")

        when:
        execute()

        then:
        def e = thrown(GradleException)
        e.message.contains("No file was changed")
        valid.bytes == before("RptFIN_PaymentLines")
        invalid.bytes == original

        when:
        execute(skipInvalid: true)

        then:
        !ReportConverter.isOldFormat(valid.bytes)
        invalid.bytes == original

        where:
        problem               | from              | to
        "not well formed"     | "</jasperReport>" | ""
        "unknown element"     | "<title>"         | "<titel/><title>"
    }

    def "migrates only the modules of the command line"() {
        given:
        def chosen = module("com.my.module", "RptFIN_PaymentLines")
        def core = copy(before("RptFIN_PaymentLines"), "modules_core/com.my.core/src/Report.jrxml")
        def other = module("com.my.other", "RptFIN_PaymentLines")

        when:
        execute([:], [pkg: "com.my.module, com.my.core"])

        then:
        !ReportConverter.isOldFormat(chosen.bytes)
        !ReportConverter.isOldFormat(core.bytes)
        ReportConverter.isOldFormat(other.bytes)
    }

    @Unroll
    def "fails and changes nothing if the modules are '#modules'"() {
        given:
        def report = module("com.my.module", "RptFIN_PaymentLines")

        when:
        execute([:], [pkg: modules])

        then:
        def e = thrown(GradleException)
        e.message.contains(message)
        report.bytes == before("RptFIN_PaymentLines")

        where:
        modules                      | message
        "com.my.module, com.my.typo" | "com.my.typo"
        ""                           | "-Ppkg is empty"
        " , "                        | "-Ppkg is empty"
    }

    def "lists the compiled reports that Jasper 7 can't load"() {
        given:
        def compiled = copy(new File(REPORTS, "before/ReportSalesPartnerProduct_srpt.jasper").bytes,
                "modules/com.my.module/src/Sub.jasper")

        when:
        def migration = new ReportMigration(converter).validate([new File(root, "modules")])

        then:
        migration.toRecompile == [compiled.toPath()]
        migration.invalid.isEmpty()
    }

    def "--check fails if a report is invalid"() {
        given:
        copy("<jasperReport xmlns=\"http://jasperreports.sourceforge.net/jasperreports\">".bytes, "modules/com.my.module/src/Invalid.jrxml")

        when:
        execute(check: true)

        then:
        thrown(GradleException)
    }

    private void execute(Map<String, Boolean> options = [:], Map<String, String> properties = [:]) {
        Project project = ProjectBuilder.builder().withProjectDir(root).withGradleUserHomeDir(GRADLE_HOME).build()
        project.repositories.mavenCentral()
        properties.each { name, value -> project.extensions.extraProperties.set(name, value) }
        JasperMigrationLoader.load(project)
        def target = project.tasks.getByName(JasperMigrationLoader.MIGRATE_TASK)
        options.each { name, value -> target.setProperty(name, value) }
        target.actions.each { it.execute(target) }
    }

    private File module(String name, String report) {
        return copy(before(report), "modules/${name}/src/${report}.jrxml")
    }

    private File copy(byte[] content, String path) {
        File file = new File(root, path)
        file.parentFile.mkdirs()
        file.bytes = content
        return file
    }

    private static byte[] before(String name) {
        return new File(REPORTS, "before/${name}.jrxml").bytes
    }

    private static String text(byte[] content) {
        return new String(content, StandardCharsets.UTF_8)
    }

    private static String normalize(String jrxml) {
        return ReportConverter.withoutRepeatedStyle(jrxml)
    }
}
