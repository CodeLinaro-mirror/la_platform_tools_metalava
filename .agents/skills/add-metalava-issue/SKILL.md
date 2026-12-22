---
name: add-metalava-issue
description: >-
  Guides adding, renaming, modifying, or documenting Metalava diagnostic
  `Issues.Issue` definitions and `IssueSet` providers in `tools/metalava`.
  Use whenever introducing a new lint, compatibility, documentation, model, or
  CLI issue, changing an issue's severity, suppression mode, or guideline link,
  or registering a new `IssueSet` / `IssueProvider`.
---

# Adding or Updating a Metalava Diagnostic Issue

Every diagnostic `Issues.Issue` in Metalava must declare required metadata,
bundle a portable CommonMark companion doc in its owning module, keep generated
`docs/issues/` files up to date, and keep CLI help tests in sync. All of these
invariants are enforced at runtime and by `IssueDocumentationTest` and
`IssuesCommandTest`.

## Checklist

1. Choose the owning `IssueSet` and module (or register a new `IssueSet` and
   `IssueProvider`).
2. Declare the `UPPER_SNAKE_CASE` property via `by issue(...)` with KDoc,
   accurate `Category`, `Severity`, required `summary`, verified public
   `guidelineUrl` (if any), and accurate `SuppressionMode`.
3. Add `<owning-module>/src/main/resources/META-INF/metalava/issues/<IssueName>.md`
   in portable CommonMark.
4. Update `metalava/src/test/java/com/android/tools/metalava/cli/help/IssuesCommandTest.kt`
   for any added, renamed, removed, or re-categorized/re-leveled issue.
5. Run `./gradlew generateIssueDocs` to regenerate `docs/issues/`.
6. Add behavioral tests for the diagnostic check (and suppression behavior) and
   run formatting plus verification tasks.

## 1. Choose (or Create) the Owning `IssueSet`

Place each issue in the module that reports it so modules stay decoupled:

| Module | `IssueSet` under `src/main/java/com/android/tools/metalava/` | Domain |
| --- | --- | --- |
| `:metalava-reporter` | `reporter/Issues.kt` | Core reporter / file I/O |
| `:metalava-model` | `model/ModelIssues.kt` | Model and `@FlaggedApi` structure |
| `:metalava-model-source` | `model/source/SourceModelIssues.kt` | Source and Javadoc parsing |
| `:metalava-model-text` | `model/text/TextModelIssues.kt` | Signature-file parsing |
| `:metalava` | `lint/ApiLintIssues.kt` | API Council lint checks |
| `:metalava` | `compatibility/CompatibilityIssues.kt` | API compatibility checks |
| `:metalava` | `api/ApiAnalysisIssues.kt` | API surface / visibility analysis |
| `:metalava` | `annotation/AnnotationIssues.kt` | Annotation extraction and merging |
| `:metalava` | `AndroidApiCheckIssues.kt` | Android-specific API checks |
| `:metalava` | `doc/DocAnalyzerIssues.kt` | Documentation analysis and stubs |
| `:metalava` | `doc/DocPluginIssues.kt` | Documentation plugin errors |
| `:metalava` | `manifest/ManifestIssues.kt` | `AndroidManifest.xml` parsing |
| `:metalava` | `stub/StubIssues.kt` | Stub generation |
| `:metalava` | `apilevels/ApiLevelsIssues.kt` | `api-versions.xml` / API history |

### Creating a New `IssueSet` (Only for a New Subsystem or Module)

1. Declare a singleton `object FooIssues : IssueSet()` and a concrete zero-arg
   delegating class:
   ```kotlin
   internal class FooIssueProvider : IssueProvider by FooIssues
   ```
   **Never** register a Kotlin `object` directly in `META-INF/services/` — its
   constructor is private, so `ServiceLoader` fails with
   `ServiceConfigurationError`.
2. Register `FooIssueProvider`'s fully qualified class name in the module's
   `META-INF/services/com.android.tools.metalava.reporter.IssueProvider` file
   (under `src/main/resources/`).
3. Verify `<module>/Android.bp` packages `src/main/resources/` (via
   `java_resource_dirs: ["src/main/resources/"]` or a `filegroup` in
   `java_resources`, formatted with `bpfmt`). Note that adding resources to a
   module that previously had none may also require updating downstream Google3
   `BUILD` resource globs on the next Metalava drop.
4. Add one representative issue from the new `IssueSet` to `expectedHelpIssues`
   (and, for a new module JAR, `expectedHelpIssueDetails`) in root
   `build.gradle.kts` so `verifyPublishedArtifacts` checks the published JAR.
5. Note that `IssueDocumentationTest` discovers companion docs under
   `metalava*/src/main/resources/META-INF/metalava/issues/`.

## 2. Declare the Issue and Metadata

Declare issues inside the `IssueSet` using `by issue(...)` (never `=`):

```kotlin
/** Brief KDoc explaining when this issue is reported. */
val EXAMPLE_CHECK by
    issue(
        defaultLevel = Severity.HIDDEN,
        category = Category.API_LINT,
        summary = "Method violates the example API guideline",
        guidelineUrl =
            "https://source.android.com/docs/setup/contribute/api-guidelines#example-anchor",
        suppression = SuppressionMode.STANDARD,
    )
```

Follow these rules for each field:

- **Name**: `UPPER_SNAKE_CASE` property name, which deterministically maps to a
  unique PascalCase ID matching `ISSUE_NAME_REGEX` (`([A-Z][a-z0-9]*)+`).
  Avoid double, leading, or trailing underscores.
- **Severity**:
  - For new `ApiLint` checks, start with `Severity.HIDDEN` (see `API-LINT.md`
    `## Updating Lint Rules`) so downstream AndroidX `androidx_with_metalava`
    stays green until a prebuilt rollout updates baselines; pass
    `--error <IssueName>` in unit tests.
  - To inherit severity from a parent issue, use the
    `issue(parent = ..., category = ..., summary = ...)` overload
    (`Severity.INHERIT` requires a registered parent; explicit severities
    forbid a parent).
- **Category**: Choose the specific `Issues.Category`. **Never** use top-level
  `Category.COMPATIBILITY` — pick one of its four subcategories
  (`BINARY_AND_SOURCE_COMPATIBILITY`, `SOURCE_COMPATIBILITY_ONLY`,
  `BINARY_COMPATIBILITY_ONLY`, or `OTHER_COMPATIBILITY`).
- **`summary` (required)**:
  - Must be non-empty, single-line, trimmed, start with `[A-Z]` or `` ` ``, and
    **not** end with a period `.` (enforced by `Issues.Issue`).
  - Plain text with optional inline backticks; concise enough for the
    `docs/issues/index.md` table and `metalava help issues <IssueName>`.
- **`guidelineUrl` (optional — verify live before setting)**:
  - Must be a valid `https://` URL with no whitespace; never use internal
    `go/` links.
  - Only link to anchors verified to exist on the live public page:
    - Android API Council guidelines:
      `https://source.android.com/docs/setup/contribute/api-guidelines#<anchor>`
      — verify the anchor exists on the published `source.android.com` page,
      not only in internal drafts (anchors can differ or be unpublished). Do
      not use `https://s.android.com/api-guidelines#<anchor>`, which redirects
      to a Gitiles directory listing that drops fragment anchors.
    - Kotlin-Java interop guide:
      `https://developer.android.com/kotlin/interop#<hyphenated-anchor>`
      (use hyphens, not underscores).
  - Omit (`null`) when no directly corresponding public guideline exists.
- **`suppression` (`SuppressionMode`) — derive from `report(...)` call sites**:
  - Audit every `reporter.report(YOUR_ISSUE, reportable, ...)` call site.
  - Use `SuppressionMode.STANDARD` (default) **only** when call sites pass a
    live in-source `Item` (class, method, field, property, parameter, package)
    as `reportable`, so `@SuppressLint`, `@SuppressWarnings`, and `@Suppress`
    actually suppress the diagnostic.
  - Use `SuppressionMode.BASELINE_AND_CLI` when call sites pass `null`, a
    `File` / `FileLocation`, a raw `PsiElement`, an `old` `TextItem` from a
    previously released signature file (for example, `RemovedClass`), or
    operate outside source elements (manifest, signature parsing, API levels,
    file I/O).
  - For compatibility checks that pass a live source `Item` in
    source-vs-signature mode (and a signature `TextItem` in
    signature-vs-signature mode), use `SuppressionMode.STANDARD` and document
    the signature-mode suppression caveat under `## Limitations`.

## 3. Write the Companion Markdown Doc

Create `<owning-module>/src/main/resources/META-INF/metalava/issues/<IssueName>.md`.
The directory layout must stay **flat** (no subdirectories), and the file must
live in the exact module whose `IssueProvider` declares the issue.

### Structure

Start directly with `## Why This Happens`. Do **not** include `# <IssueName>`,
the metadata table, or `## Suppression and Configuration` — `IssueDocGenerator`
and `IssueCommand` generate those automatically from `Issues.Issue`.

Use these sections:

1. `## Why This Happens` — explain what triggers the diagnostic and why it
   matters to API callers, binary/source compatibility, or tooling.
2. `## Example` — concise before/after fenced code blocks (`java`, `kotlin`,
   `xml`, or `text`) showing invalid and fixed usage. Omit only when a code
   example adds no value (such as pure CLI or I/O errors).
3. `## How to Fix` — concrete, actionable bullets for resolving the issue.
4. `## Limitations` (or `## Relationship to API Guidelines and Limitations` when
   referencing a guideline with notable differences) — explicitly document:
   - Any divergence between Metalava's static check and the referenced API
     guideline, plus aspects Metalava cannot enforce statically (such as
     runtime behavior or semantic intent).
   - Execution-mode or flag gates (such as `--api-lint`, `--doc-stubs`,
     `--extract-annotations`, `android.*` package scoping, or source vs.
     signature comparison mode).
   - Known heuristics, false positives/negatives, or suppression caveats.

### Portable CommonMark Rules

Companion docs are checked by `IssueDocumentationTest.validatePortableMarkdown`
so they render cleanly in Gitiles, Google3 `g3doc`, DevSite, and terminal help:

- **Forbidden outside inline code spans and fenced code blocks**:
  - Raw HTML tags or comments (`<span>`, `<br>`, `<!-- ... -->`).
  - Attribute blocks (`{.good}`, `{#id}`, `{:...}`), including on code fence
    info strings (write ```` ```java ````, never ```` ```java {.good} ````).
  - Include or template directives (`<<...>>`, `{% ... %}`).
  - Unclosed fenced code blocks.
  - Internal `go/` shortlinks.
- Always wrap generic types or placeholders containing angle brackets in
  backticks in prose (for example, `` `List<String>` `` or `` `<T>` ``) so they
  are not parsed as raw HTML.
- Authoring conventions: avoid LaTeX math (`$...$`), wrap prose lines to 100
  characters max, use LF line endings, and end with a single trailing newline.

## 4. Regenerate Docs and Update Tests

1. Regenerate checked-in `docs/issues/` (`index.md` and `<IssueName>.md`):
   ```bash
   ./gradlew generateIssueDocs
   ```
   Never hand-edit files under `docs/issues/`. When renaming or removing an
   issue, delete the old companion resource file under
   `src/main/resources/META-INF/metalava/issues/` and let `generateIssueDocs`
   prune the stale page from `docs/issues/`.
2. Update `metalava/src/test/java/com/android/tools/metalava/cli/help/IssuesCommandTest.kt`:
   the `Test help` assertion lists every registered issue alphabetically with
   its category and default severity.
3. Add or update unit/driver tests exercising the new diagnostic (including
   suppression behavior matching `SuppressionMode`). Follow the commit
   structuring rules in `AGENTS.md` (pre-fix tests in a preceding commit when
   applicable).
4. If renaming or removing an issue listed in root `build.gradle.kts`
   (`expectedHelpIssues` or `expectedHelpIssueDetails`), update that entry too.

## 5. Verify

Run formatting in its own Gradle invocation before verification checks:

```bash
./gradlew ktFormat
./gradlew generateIssueDocs
./gradlew :metalava-reporter:test :metalava:test --tests "*Issue*" ktCheck
```

Also run tests for the owning module and the new check itself, and preview the
CLI help output locally:

```bash
./gradlew -q :metalava:run --args="help issues <IssueName>"
```

Before uploading changes, run a full `./gradlew` (which executes all tests,
`lint`, `ktCheck`, `checkApi`, and `verifyPublishedArtifacts`) and ensure
`git status` has no unstaged `docs/issues/` drift.
