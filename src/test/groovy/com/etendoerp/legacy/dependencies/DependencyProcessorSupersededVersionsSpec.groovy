package com.etendoerp.legacy.dependencies

import com.etendoerp.legacy.dependencies.container.ArtifactDependency
import org.gradle.api.artifacts.ModuleVersionIdentifier
import org.gradle.api.artifacts.ResolvedArtifact
import org.gradle.api.artifacts.ResolvedModuleVersion
import spock.lang.Specification

class DependencyProcessorSupersededVersionsSpec extends Specification {

    def "a library of a module is dropped only when the runtime classpath has another version of it"() {
        given:
        def modules = [module('com.fasterxml', 'jackson-core', '2.13.2'),
                       module('com.acme', 'only-in-module', '1.0'),
                       module('com.acme', 'same-version', '3.1')]
        def runtime = [runtime('com.fasterxml', 'jackson-core', '2.20.0'),
                       runtime('com.acme', 'same-version', '3.1')]

        expect:
        names(modules, runtime) == ['only-in-module-1.0.jar', 'same-version-3.1.jar']
    }

    def "artifacts that differ in group or classifier are different libraries"() {
        given:
        def modules = [module('jfree', 'jfreechart', '1.0.12'),
                       module('io.netty', 'epoll', '4.0', '-linux-x86_64')]
        def runtime = [runtime('org.jfree', 'jfreechart', '1.5.4'),
                       runtime('io.netty', 'epoll', '4.1')]

        expect:
        names(modules, runtime) == ['jfreechart-1.0.12.jar', 'epoll-4.0-linux-x86_64.jar']
    }

    private static List<String> names(List<ArtifactDependency> modules, List<ResolvedArtifact> runtime) {
        DependencyProcessor.withoutSupersededVersions(modules*.locationFile, modules, runtime)*.name
    }

    private static ArtifactDependency module(String group, String name, String version, String classifier = '') {
        def artifact = new ArtifactDependency(null)
        artifact.group = group
        artifact.name = name
        artifact.version = version
        artifact.locationFile = new File("${name}-${version}${classifier}.jar")
        return artifact
    }

    private ResolvedArtifact runtime(String group, String name, String version) {
        def id = Stub(ModuleVersionIdentifier) { getGroup() >> group; getName() >> name; getVersion() >> version }
        def moduleVersion = Stub(ResolvedModuleVersion) { getId() >> id }
        return Stub(ResolvedArtifact) { getModuleVersion() >> moduleVersion; getFile() >> new File("${name}-${version}.jar") }
    }
}
