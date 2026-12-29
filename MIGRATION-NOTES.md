# Migration notes: Gradle 9 / Java 25 (27.1.0)

Internal notes for plugin maintainers. They are not part of the client-facing migration guide: for projects
the plugin is a black box, and task names and behaviour stay the same.

- Target: plugin 27.1.0 on Gradle 9.9.4 (Groovy 4.0.33, bundled with Gradle). Java 25 comes after the
  Gradle 9 work; everything here was built and tested on JDK 17 first, so Gradle errors and Java errors stay
  separate.
- Jira: ETC-144 (epic ETP-2587). Branch: `feature/ETC-144-Y27`, from `prerelease/27.1` (2.3.2).
- Each entry: what failed, why, what changed. Classification: Compile/Runtime · Build/Plugin code/Tests.

---

## G1. Gradle wrapper 8.12.1 → 9.9.4

Compile · Build. `./gradlew wrapper --gradle-version 9.9.4 --distribution-type bin` (run on 8.12.1, JDK 17).
Updates `gradle/wrapper/*`, `gradlew`, `gradlew.bat`. Gradle 9 needs JDK 17 or later to run.

## G2. `org.gradle.util.VersionNumber` removed

Compile · Plugin code.

- Error: `unable to resolve class org.gradle.util.VersionNumber` (`consistency/EtendoArtifactsComparator.groovy`).
- Cause: Gradle 9 removed the public `org.gradle.util` helpers; there is no public replacement.
- Change: new `consistency/ArtifactVersionNumber.groovy` with the same parsing and ordering rules
  (`<major>.<minor>.<micro>` + qualifier after `.` or `-`, release > same version with qualifier, qualifiers
  compared case-insensitively, unparseable → 0.0.0, int overflow throws). Checked against the Gradle 8.12.1
  class on 729 version pairs (snapshots, timestamped snapshots, RC/beta qualifiers, malformed strings):
  identical results. Covered by `ArtifactVersionNumberSpec`.

## G3. Groovy 3 → Groovy 4

Compile · Build + Plugin code. Gradle 9 runs plugins with Groovy 4 (4.0.33 in 9.9.4).

- Dependencies: `org.codehaus.groovy:groovy-sql/groovy-ant:3.0.22` → `org.apache.groovy:groovy-sql:4.0.33`
  with `transitive = false` (Groovy core and `groovy-ant` come from Gradle; a second Groovy core on the
  plugin classpath must be avoided). Keep the version equal to the Groovy that Gradle bundles when the
  wrapper changes (`ls ~/.gradle/wrapper/dists/gradle-<v>-bin/*/gradle-<v>/lib/groovy-*.jar`).
- Moved classes: `groovy.util.AntBuilder` → `groovy.ant.AntBuilder`, `groovy.util.XmlParser` →
  `groovy.xml.XmlParser`. The code used them through Groovy's default `groovy.util.*` import, so they need an
  explicit import now (errors: `unable to resolve class AntBuilder / XmlParser`). Files: `DependencyArtifact`,
  `EtendoArtifactMetadata`, `DependenciesUtils`, `ModulesUtils`, `BuildMetadata`, and two tests.

## G4. `Project.exec { }` removed

Runtime · Plugin code. **Compiles fine** (Groovy resolves the call at run time) and fails only when the task
runs, with `MissingMethodException`.

- Calls: `css/CssCompileLoader` (sass), `setup/applicator/ModuleApplicator` (4× git clone),
  `setup/SetupApplyTemplatesTask` (`./gradlew setup`), `setup/ModuleManager` (2× git info).
- Change: `gradleutils/ProjectExec.exec(project) { … }` on top of the `ExecOperations` service. Same closure
  (delegate first on `ExecSpec`), same `ExecResult`, same exception on a non-zero exit unless
  `ignoreExitValue = true`. Closure bodies unchanged. `Project.javaexec` is also gone (not used).

## G5. `ProjectDependency.getDependencyProject()` removed

Runtime · Plugin code. Same as G4: only fails at run time.
`legacy/dependencies/ResolverDependencyUtils.loadDependenciesMap`: `projectDependency.getDependencyProject()`
→ `project.project(projectDependency.path)` (`getPath()` exists since Gradle 8.11).

## G6. `LenientConfiguration.getArtifacts(Spec)` removed

Runtime · Plugin code. `legacy/dependencies/container/DependencyContainer.filterDependenciesFiles` (path taken
when `ignoreUnresolvedArtifacts` is on): `getArtifacts(Specs.satisfyAll())` → `getArtifacts()` (same result:
the spec accepted everything).

## G7. Spock 2.0-M4 → 2.3 (tests)

Compile/Runtime · Tests.

- BOM `spock-bom:2.0-M4-groovy-3.0` → `2.3-groovy-4.0`; `spock-reports` `2.0-groovy-3.0` →
  `2.5.1-groovy-4.0`; dropped `groovy-all:3.0.22` (Groovy comes from Gradle).
- `src/test/resources/SpockConfig.groovy`: the `runner { report { … } }` block no longer exists in Spock 2.3
  (`RuntimeException: Cannot find a slot named 'enabled'`, every spec fails at discovery). Removed; HTML
  reports come from spock-reports, which doesn't read it.
- Mocking classes needs a code generation library in Spock 2.3 (`CannotCreateMockException: … Mocking of
  non-interface types requires a code generation library`, 166 failures): added `testRuntimeOnly`
  `net.bytebuddy:byte-buddy:1.17.7` and `org.objenesis:objenesis:3.4`.

## G8. `copyRecursive()` on the `default` configuration refused

Runtime · Plugin code. Every build fails while configuring the project:
`Calling configuration method 'copyRecursive()' is not allowed for configuration 'default', which has permitted
usage(s): Consumable` (`ModulesConfigurationUtils.configureMainProject`, and the same call per module subproject
in `ModulesConfigurationLoader`).

- Cause: Gradle 9 makes `default` consumable only; `copyRecursive()` is only allowed on resolvable
  configurations.
- Change: `ModulesConfigurationUtils.createDefaultConfigCopy(project)` builds the `defaultCopy` configuration
  explicitly, with what `copyRecursive()` copied: dependencies and dependency constraints of the whole
  hierarchy, exclude rules, transitive flag; resolvable and consumable, like the old copy. `default`
  declares no attributes.
- It must stay consumable: the root project depends on each module's `defaultCopy` by name
  (`configurePomContainer` sets it as the `DefaultProjectDependency` target configuration). A first version
  made it resolvable only; a project with source modules (`Classic/EtendoBaseG9`) then failed while
  configuring: `A dependency was declared on configuration 'defaultCopy' of 'project ':modules:…'' but no
  variant with that configuration name exists`. A project without modules does not hit it.
  The other `copyRecursive()` calls (`DependencyProcessor`, `ResolutionUtils`, `ExpandUtils`) copy the
  plugin's own resolvable configurations and are not affected (not yet exercised at run time: expand and
  publish tasks).

## G9. Module jars read the test class output (implicit dependency)

Runtime · Plugin code. `./gradlew test --tests "<module>.*"` in a project with source modules (as the CI
bundle tests job runs it) fails: `A problem was found with the configuration of task
':modules:<module>:compileTestJava' … Property has implicit dependency … Task ':modules:<module>:jar' uses
this output of task ':modules:<module>:compileTestJava' without declaring an explicit or implicit dependency`.

- Cause: the module jar copies `build/classes/**` of the module (classes the build validations compile with
  Ant), which takes in `build/classes/java/test`, the default output of the module's `compileTestJava`.
  Gradle 8 did not validate it (that task is `NO-SOURCE` in modules, see CI bundle-tests-8); Gradle 9 does.
- Change: `JarTaskGenerator` and `MavenPublicationConfig` exclude `build/classes/*/test/**` from that copy.
  Test classes were never meant to be in the jar.

## New task: `jasper.migrate` (ETC-127)

- It migrates the `.jrxml` files of the modules to JasperReports 7; with `--check` it only validates them
  (`--dry-run` belongs to Gradle: it skips the task). Usage: migration guide of `etendo_core`, case D1.
- Code: `com.etendoerp.jasper`. The Jasper 6 and Jasper 7 libraries are resolved when the task runs, in detached
  configurations, and each has its own class loader. They are not dependencies of the plugin or of the project.
- `ModelCopier` copies the design field by field and reports what has no place in Jasper 7; it never drops anything silently.
- All the reports are converted in memory and checked before any file is written.

## Checked and still available in Gradle 9.9.4

`Project.getBuildDir()` (deprecated, still works; 43 uses), `Project.task(…)`, `TaskContainer.create(…)`,
`Gradle.addBuildListener` / `projectsEvaluated` / `buildFinished`, `ResolvedConfiguration.getResolvedArtifacts`,
`LenientConfiguration.getArtifacts()`, and the internal classes the plugin uses
(`DefaultModuleVersionIdentifier.newId`, `DefaultModuleComponentSelector.newSelector`,
`DefaultModuleComponentIdentifier.newId`, `DefaultProjectComponentSelector`, `OperatingSystem.current()`,
`ProgressLoggerFactory`). Checked with `javap` against the 9.9.4 jars.

## Test status

| Date | Gradle / JDK | Scope | Result |
|---|---|---|---|
| 2026-12-21 | 8.12.1 / 17 | compile (baseline, before changes) | OK |
| 2026-12-21 | 9.9.4 / 17 | unit specs (`consistency`, `connections`, `autoconfig`, `setup`, `legacy`, `dependencies`): 501 + 18 new | all pass |
| — | 9.9.4 / 17 | TestKit suites (`com.etendoerp.gradle.tests.*`, need PostgreSQL + Nexus) | pending |
| 2026-12-21 | 9.9.4 / 17 | real project, core in source format (`Classic/EtendoCoreG9`, copy of the Classic core env, Tomcat 11.0.29, PG 18.2), plugin from `publishToMavenLocal`, testing plugin still 3.0.0-SNAPSHOT: `tasks`, `setup`, `update.database`, `compile.complete`, `smartbuild`, Tomcat start, login, JSON REST datasource | all OK after G8 |
| — | 9.9.4 / 17 | expand, publish, module JAR install tasks; bundles environment | pending |

## Pending

- Plugin build script warnings (Gradle 10 removals, not errors on 9): space assignment (`version x`,
  `url x`), multi-string dependency notation (`group: …, name: …`), external process (`git rev-parse`) at
  configuration time.
- `project.buildDir` → `project.layout.buildDirectory` (43 uses, deprecated, not removed in 9).
- Deprecations printed by the test run (`--warning-mode all`), all removed in Gradle 10: `Project.getAnt()`
  (11×) and `Task.getAnt()` (2×) — the plugin drives `build.xml` through Ant, so Gradle 10 needs a different
  Ant bridge; `MavenArtifactRepository.getArtifactUrls()`; `DomainObjectCollection.findAll(Closure)`
  (`ResolverDependencyUtils.mainProjectDependencies`, …); a `Project` object used as dependency notation;
  `AbstractCompile.destinationDir`.
- Known, not from this work: `log4j ERROR Appenders contains an invalid element or attribute
  "OBRebuildAppender"` at Tomcat start and in Ant tasks; already in the environment's log of 2026-11-27
  (Gradle 8).
- Java 25 (after the Gradle 9 work is verified).
