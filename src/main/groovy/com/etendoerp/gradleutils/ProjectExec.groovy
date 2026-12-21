package com.etendoerp.gradleutils

import org.gradle.api.Action
import org.gradle.api.Project
import org.gradle.process.ExecOperations
import org.gradle.process.ExecResult
import org.gradle.process.ExecSpec

import javax.inject.Inject

/**
 * Runs external processes from plugin code.
 *
 * Gradle 9 removed Project.exec(Closure). This helper keeps the same call shape
 * ({@code ProjectExec.exec(project) { commandLine ... }}) on top of the ExecOperations service:
 * the closure configures an ExecSpec exactly as before (delegate first), and the ExecResult
 * is returned. A non-zero exit value still throws unless the closure sets ignoreExitValue.
 */
class ProjectExec {

    static ExecResult exec(Project project, @DelegatesTo(value = ExecSpec, strategy = Closure.DELEGATE_FIRST) Closure configure) {
        return execOperations(project).exec(new Action<ExecSpec>() {
            @Override
            void execute(ExecSpec spec) {
                Closure closure = (Closure) configure.clone()
                closure.resolveStrategy = Closure.DELEGATE_FIRST
                closure.delegate = spec
                if (closure.maximumNumberOfParameters == 0) {
                    closure.call()
                } else {
                    closure.call(spec)
                }
            }
        })
    }

    static ExecOperations execOperations(Project project) {
        return project.objects.newInstance(ExecOperationsHolder).execOperations
    }

    static abstract class ExecOperationsHolder {
        @Inject
        abstract ExecOperations getExecOperations()
    }
}
