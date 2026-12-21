package com.etendoerp.consistency

import spock.lang.Specification
import spock.lang.Unroll

/**
 * ArtifactVersionNumber replaces org.gradle.util.VersionNumber (removed in Gradle 9).
 * Expected results were taken from the Gradle 8.12.1 class.
 */
class ArtifactVersionNumberSpec extends Specification {

    @Unroll
    def "'#a' compared to '#b' is #expected"() {
        expect:
        Integer.signum(ArtifactVersionNumber.parse(a) <=> ArtifactVersionNumber.parse(b)) == expected

        where:
        a                             | b                             || expected
        '27.1.0'                      | '27.1.0'                      || 0
        '27.1.0'                      | '27.1.0-SNAPSHOT'             || 1
        '27.1.0.1795808092-SNAPSHOT'  | '27.1.0.1795808091-SNAPSHOT'  || 1
        '27.1.0'                      | '27.1.0.1795808091-SNAPSHOT'  || 1
        '3.0.10'                      | '3.0.1'                       || 1
        '2.10.0'                      | '2.3.2'                       || 1
        '27.1'                        | '27.1.0'                      || 0
        '1.0.0-beta'                  | '1.0.0-Beta'                  || 0
        '3.0.1-rc1'                   | '3.0.1-RC2'                   || -1
        'abc'                         | '0.0.0'                       || 0
        '1.2.3.4.5'                   | '1.2.3'                       || -1
    }

    def "unparseable versions are UNKNOWN"() {
        expect:
        ArtifactVersionNumber.parse(v) == ArtifactVersionNumber.UNKNOWN

        where:
        v << [null, '', 'abc', 'v1.2', '1.2-', '1.2.']
    }

    def "a numeric part larger than an int throws, as the Gradle class did"() {
        when:
        ArtifactVersionNumber.parse('99999999999')

        then:
        thrown(NumberFormatException)
    }
}
