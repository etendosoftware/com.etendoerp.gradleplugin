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
| — | 9.9.4 / 17 | real project test run (publishToMavenLocal + an Etendo environment) | pending |

## Pending

- Plugin build script warnings (Gradle 10 removals, not errors on 9): space assignment (`version x`,
  `url x`), multi-string dependency notation (`group: …, name: …`), external process (`git rev-parse`) at
  configuration time.
- `project.buildDir` → `project.layout.buildDirectory` (43 uses, deprecated, not removed in 9).
- Java 25 (after the Gradle 9 work is verified).
