# Release Workflow

A reusable GitHub Actions workflow for automating releases of Gradle-based projects with semantic
versioning, Maven publishing, and branch management.

## Overview

The release workflow (`release.yml`) provides:

- **Semantic versioning** - Automatic version bumping (major, minor, patch)
- **Maven publishing** - Build and publish to Maven Central
- **Branch management** - Automatic syncing of main, develop, and ci-release branches
- **GitHub releases** - Automatic release creation with generated notes
- **Snapshot support** - Optional snapshot releases without branch updates
- **Signing** - Automatic artifact signing with GPG

## Usage

### In Your Project

Create a workflow file (e.g., `.github/workflows/publish-new-version.yml`) in your project:

```yaml
name: Publish New Version

on:
  workflow_dispatch:
    inputs:
      bump:
        description: 'Version bump type (major, minor, patch)'
        required: true
        type: choice
        options:
          - patch
          - minor
          - major
      snapshot:
        description: 'Snapshot release'
        required: false
        type: boolean
        default: false

concurrency:
  group: release
  cancel-in-progress: false

jobs:
  release:
    uses: GetStream/stream-build-conventions-android/.github/workflows/release.yml@develop
    with:
      bump: ${{ inputs.bump }}
      snapshot: ${{ inputs.snapshot }}
      release-bot-client-id: ${{ vars.ANDROID_RELEASE_BOT_CLIENT_ID }}
    secrets:
      release-bot-private-key: ${{ secrets.ANDROID_RELEASE_BOT_PRIVATE_KEY }}
      maven-central-username: ${{ secrets.MAVEN_USERNAME }}
      maven-central-password: ${{ secrets.MAVEN_PASSWORD }}
      signing-key: ${{ secrets.SIGNING_KEY }}
      signing-key-id: ${{ secrets.SIGNING_KEY_ID }}
      signing-key-password: ${{ secrets.SIGNING_PASSWORD }}
```

### Requirements

Your project must have:

1. **Branch structure**:
    - `develop` - Development branch (default branch to release from)
    - `main` - Production branch
    - `ci-release` - Created automatically during release

2. **Version file**: A properties file with semantic version (defaults to `gradle.properties`, but
   can be customized via the `version-properties-file` input):
   ```properties
   version=1.2.3
   ```

3. **Gradle project**: A Gradle project with a `publish` task configured

## Inputs

| Input                     | Required | Default             | Description                                     |
|---------------------------|----------|---------------------|-------------------------------------------------|
| `bump`                    | Yes      | -                   | Version bump type: `major`, `minor`, or `patch` |
| `snapshot`                | No       | `false`             | Whether this is a snapshot release              |
| `version-properties-file` | No       | `gradle.properties` | Path to file containing version                 |
| `publish-targets`         | No       | `streamRepo`        | Where to publish: `streamRepo`, `central`, or both |
| `release-notes-card`      | No       | `true`              | Put a GitHub alert at the top of the release notes |
| `release-notes-card-message` | No    | `''`                | Alert markdown, `{tag}` is replaced. Empty = the Stream repository setup card |
| `release-notes-card-level` | No      | `IMPORTANT`         | `NOTE`, `TIP`, `IMPORTANT`, `WARNING` or `CAUTION` |
| `sbom`                    | No       | `false`             | Attach a CycloneDX SBOM to the GitHub Release (see below) |

The default card tells customers the release is on the Stream repository, not
Maven Central, and shows the one line of setup they need. It is skipped when
`central` is a target, and from **2027-01-01** it is skipped altogether, so it
retires without touching every repo. A custom message is never skipped.

## Stages

A release runs as five jobs. A snapshot skips `prepare` and `post-release`.

```
prepare ──► build ──► upload ──► post-release ──► notify
```

| Job            | Holds                     | Does                                                                     |
|----------------|---------------------------|--------------------------------------------------------------------------|
| `prepare`      | release bot App key       | Bump, check the tag, push the release branch                             |
| `build`        | signing key               | Check out the release branch, `./gradlew publish`, hand off the staged tree |
| `upload`       | R2 credential             | Upload the tree and wait until the Stream repository reports `PUBLISHED` |
| `sbom`         | nothing                   | With `sbom: true`: generate the SBOM of the release branch, hand it on   |
| `post-release` | release bot App key       | Tag and create the GitHub Release, label PRs, sync branches              |
| `notify`       | Slack webhook             | One message with each stage's result and what to do about a failure    |

Nothing is tagged and no GitHub Release exists until `post-release`, which waits
for the upload when the Stream repository is the only target. When that is the
only target, a run that fails before `post-release` published nothing: fix the
cause and dispatch again, which overwrites the release branch the failed run
left behind. With `central` among the targets, follow the advice in the Slack
message: the release may already be on Central.

`notify` reports every outcome of a release, and only failures of a snapshot.

## SBOM

With `sbom: true`, a release's GitHub Release carries
`<repository>-<version>.cdx.json`, a CycloneDX 1.6 SBOM of what the published
modules ship, generated by the [`generate-sbom`](../actions/generate-sbom)
action. The `sbom` job runs next to `upload` and holds no secret, since the
CycloneDX plugin is downloaded when it runs. If it fails, the release is created
without the SBOM: nothing else waits on it or fails because of it, and `notify`
does not report it. Snapshots get no SBOM.

## Secrets

A release pushes to the protected source branch and to `main`, and creates the
GitHub Release, through a GitHub App: the jobs mint short-lived tokens from its
private key. Pass the App's client ID as the `release-bot-client-id` input and its key as
the `release-bot-private-key` secret. The App needs Contents, Workflows, Pull
requests and Issues write on the repository, and must be allowed to bypass the
protection on the source branch and `main`. Snapshots push nothing and need
neither.

The workflow no longer accepts a `github-token` secret. A caller that bumps its
pin must drop `github-token` and pass the App in the same change, or every
dispatch fails before it starts.

| Secret                    | Required | Description                                                                         |
|---------------------------|----------|-------------------------------------------------------------------------------------|
| `release-bot-private-key` | Releases | Private key of the release bot GitHub App                                           |
| `maven-central-username`  | Yes      | Maven Central username for publishing                                               |
| `maven-central-password`  | Yes      | Maven Central password for publishing                                               |
| `signing-key`             | Yes      | GPG signing key for artifact signing                                                |
| `signing-key-id`          | Yes      | GPG signing key ID                                                                  |
| `signing-key-password`    | Yes      | GPG signing key password                                                            |

Four more are needed only when `publish-targets` includes `streamRepo`. They are
an **R2 S3 credential scoped to the staging bucket**, not a Cloudflare API token,
and they are read only by the upload jobs — which never see the signing key.

| Secret                          | Required | Description                                      |
|---------------------------------|----------|--------------------------------------------------|
| `stream-repo-endpoint`          | No       | S3 API endpoint of the R2 account                |
| `stream-repo-bucket`            | No       | Staging bucket name                              |
| `stream-repo-access-key-id`     | No       | R2 access key id, scoped to the staging bucket   |
| `stream-repo-secret-access-key` | No       | R2 secret access key                             |

## Publish targets

`publish-targets` selects the repositories a run publishes to. It reaches Gradle
as `ORG_GRADLE_PROJECT_streamPublishTargets` — an environment variable rather
than `-P`, so a value containing a space cannot word-split into a second Gradle
argument. An unrecognised name fails the build rather than being skipped.

**Two defaults, and they differ on purpose.** This input defaults to
`streamRepo`, and CI always passes it explicitly. The *plugin* falls back to
`central` when nothing passes the property at all, which covers the two cases
where that happens:

- **Local builds.** `publishToMavenLocal` with no property would otherwise take
  the `streamRepo` path, and vanniktech makes signing required for any non
  `-SNAPSHOT` version — breaking the usual `-Pversion=local-test` flow with
  `no configured signatory`.
- **New plugin, old workflow.** SDK repos bump the `release.yml` pin and the
  plugin version from different Dependabot ecosystems (`github-actions` and
  `gradle`), so they arrive as separate PRs and this window is routine. An old
  workflow passes no property; defaulting to `streamRepo` there would stage to
  disk with nothing to upload it, and release and sync a version whose artifacts
  exist nowhere.

| Value                  | Effect                                                              |
|------------------------|---------------------------------------------------------------------|
| `streamRepo`           | The Stream repository only. **The default**                         |
| `central`              | Maven Central only. The fallback, opted into per repo               |
| `streamRepo,central`   | Both, from one `./gradlew publish` and one set of signed bytes      |

The Stream repository is the default because not depending on Central is the
point of the exercise. Nothing changes for a repo until it bumps its pinned
conventions SHA, so **that bump is the cutover for that repo** — deliberate, and
one repo at a time. A repo that is not ready passes `central` explicitly.

Both at once is the dual-publish window rather than a special mode: `publish`
pushes to every declared repository, so a single run produces a Central release
and a staged tree for the Stream repository. While both are live Central stays
authoritative — a failed upload fails the run but does not block the branch sync.

**This repo is the pilot, and it publishes to `streamRepo` only** — no dual
publish, no exception. The plugin is an ordinary Maven artifact under
`io/getstream/` like everything else, and it goes first because it is the
cheapest thing to get wrong: a plugin that will not resolve blocks the handful of
Android repos we own, while an SDK that will not resolve blocks every customer
build.

Nothing breaks when Central stops receiving it, for the same reason it does not
break for an SDK: **every version already on Central stays there and stays
resolvable.** A repo that does not bump its pin never notices. A repo that does
bump adds our repository to its `pluginManagement.repositories` in the same pull
request, because the new version exists nowhere else.

There is no bootstrap deadlock either. This repo's own build applies `base`,
`kotlin-jvm`, `detekt`, `spotless` and `dokka` — never the plugin it produces —
so republishing it never depends on resolving it.

Publishing here only is also what makes the pilot mean something. Consumers
resolve the plugin on **every** build, so each PR exercises publish and resolve
together rather than once per release — and with the artifact in no other
repository, a consumer that lists ours has to actually reach it, instead of
falling back to Central and reporting green while exercising nothing.

**One bootstrap step, once.** `release.yml` references the upload action as
`@main`, matching `bump-version` and `setup-gradle`, so `main` has to carry it
before any upload job runs. After this merges to `develop`, fast-forward it:

```
git push origin origin/develop:main
```

`main` is the stable mirror and sits behind `develop` by whatever has not been
released, so this is the same move `sync_branches` makes at the end of a release
— just done directly instead of as a side effect of one. Nothing needs to be
published to Central to get there.

The `central` option on the dispatch input stays as a manual escape hatch if a
release ever has to go out before the Stream repository can take it.

## Snapshot vs Production Releases

Both release types bump the version and run `./gradlew publish`. The key differences:

| Feature            | Production (`snapshot: false`) | Snapshot (`snapshot: true`) |
|--------------------|--------------------------------|-----------------------------|
| Version commit     | Pushed to ci-release           | Local only                  |
| Branch updates     | main and develop synced        | No branches updated         |
| GitHub release     | Created with tag, after upload | Not created                 |
| Slack              | Success and failure            | Failure only                |
| `SNAPSHOT` env var | `"false"`                      | `"true"`                    |

## API Docs

The release workflow does not build API docs. `publish-api-docs.yml` builds the
Dokka HTML site and pushes it to `gh-pages`, off the release's critical path.
Repos that publish API docs trigger it on push to `main`, which the release
workflow fast-forwards after every `develop` release:

```yaml
name: Publish API Docs

on:
  push:
    branches: [main]
  workflow_dispatch:

jobs:
  docs:
    uses: GetStream/stream-build-conventions-android/.github/workflows/publish-api-docs.yml@<sha>
    permissions:
      contents: write
    secrets:
      slack-webhook-url: ${{ secrets.SLACK_WEBHOOK_ANDROID_CICD }}
```

Manual runs publish only from `main`. Failures post to the Slack webhook.

## Release Notes

`release-notes.yml` rewrites the notes of a published release so integrators can
read them quickly, grades the result, and publishes it. Run it from its own
workflow on `release: published`, never from the release workflow, so a failure
never blocks a release:

```yaml
name: Release Notes

on:
  release:
    types: [published]
  workflow_dispatch:
    inputs:
      tag:
        description: 'Release tag to rewrite, for example v1.40.0'
        required: true
        type: string

jobs:
  notes:
    uses: GetStream/stream-build-conventions-android/.github/workflows/release-notes.yml@<sha>
    permissions:
      contents: write
      pull-requests: read
    with:
      enabled: ${{ vars.RELEASE_NOTES_ENABLED == 'true' }}
      tag: ${{ inputs.tag || github.event.release.tag_name }}
      product: 'Stream Video Android SDK'
      openai-model: ${{ vars.OPENAI_MODEL }}
    secrets:
      openai-api-key: ${{ secrets.OPENAI_API_KEY }}
      slack-webhook-url: ${{ secrets.SLACK_WEBHOOK_ANDROID_CICD }}
```

How it works:

1. The script collects the facts without a model: the pull requests between the
   two tags, public API removed or changed (from the `.api` dumps), changed
   default values, and the manifest, ProGuard and dependency diffs.
2. The model writes the notes as JSON, following `.github/actions/release-notes/STYLE.md`.
   The script validates them (every pull request cited once, an action on every
   upgrade note, a `Binary change` note for every removed API, entries under 35
   words, the page under 600 words outside the upgrade table) and renders the Markdown.
3. A second model call grades the notes against `JUDGE.md`, and the script adds
   the measured points. A behavior change the notes don't disclose, or an API
   name that doesn't exist, caps the score at 59. Notes that are not green are
   rewritten once with the findings, and the better grade is kept.
4. The score sets the color and the path:

| Color  | Score | Publishing                                                          |
|--------|-------|---------------------------------------------------------------------|
| Green  | ≥ 85  | `publish` replaces the notes                                        |
| Yellow | ≥ 60  | `publish-reviewed` waits for approval; Slack warning                |
| Red    | < 60  | `publish-reviewed` waits for approval; Slack warning                |

The proposed notes, the original notes and the grade are uploaded as the
`release-notes` artifact and shown in the run summary. Until notes are
published, the original notes stay.

Setup in the calling repository:

- Variable `RELEASE_NOTES_ENABLED`: `true` to turn it on. When `enabled` is
  false, every job is skipped and the run succeeds.
- Variable `OPENAI_MODEL` and secret `OPENAI_API_KEY`. When enabled without
  them, the run fails with a clear message; the release is unaffected.
- Environment `release-notes-review` with required reviewers. Environment
  `release-notes-publish` without reviewers.

Thresholds (`green-threshold`, `yellow-threshold`) and the paths that never
reach integrators (`non-sdk-paths`) are inputs.

**One bootstrap step, once.** `release-notes.yml` loads the action as `@main`,
like the other conventions actions, and `main` only moves at the end of a
release. Until `main` carries `.github/actions/release-notes`, the `generate`
job fails with `Can't find 'action.yml'` and the notes stay as they are. After
this merges to `develop`, fast-forward `main` the same way as for the upload
action above:

```
git push origin origin/develop:main
```

## Dependency Review

`dependency-review.yml` checks a pull request for dependencies with known
vulnerabilities, Gradle dependencies included. GitHub cannot read Gradle
dependencies from the build files, so the workflow has three jobs that run one
after another:

1. Gradle resolves the dependencies into a list.
2. The list is submitted to GitHub's dependency graph.
3. Dependency Review compares the pull request with its base branch.

The review runs after the submission on purpose. GitHub caches the comparison
it returns, so a review that asks before the list is in keeps getting the
answer without the Gradle dependencies.

On a push the workflow stops after the submission. That keeps the list of the
default branch current, which is what Dependabot alerts read.

```yaml
name: Dependency Review

on:
  pull_request:
  push:
    branches: [develop]
  workflow_dispatch:

concurrency:
  group: ${{ github.workflow }}-${{ github.event_name == 'pull_request' && github.ref || github.sha }}
  cancel-in-progress: ${{ github.event_name == 'pull_request' }}

permissions:
  contents: read

jobs:
  dependency-review:
    uses: GetStream/stream-build-conventions-android/.github/workflows/dependency-review.yml@<sha>
    permissions:
      contents: write
    with:
      exclude-projects: ':app|:benchmark'
```

- `exclude-projects` is a regex that must match the whole project path. List
  every project that is not published, such as sample apps and test modules,
  so alerts are only about what the repo ships.
- `include-configurations` defaults to `releaseRuntimeClasspath|runtimeClasspath`,
  the runtime classpaths of Android and JVM modules.
- The calling job needs `contents: write` for the submission. The other two
  jobs keep read access.
- Keep one run per commit on the default branch, as the `concurrency` block
  above does. A commit without a submitted list makes every Gradle dependency
  of the next pull request look newly added.
- Pull requests from forks and from Dependabot cannot submit. For them the
  review still checks everything except Gradle.
- Whatever the filters say, the Gradle action also reports the Gradle version
  that runs the build, as `org.gradle:gradle-core`. Dependabot alerts then
  cover the Gradle wrapper too.

## Environment Variables

The workflow sets these environment variables during the publish step:

| Variable                                        | Description                                                    |
|-------------------------------------------------|----------------------------------------------------------------|
| `SNAPSHOT`                                      | `"true"` or `"false"` - Access via `System.getenv("SNAPSHOT")` |
| `ORG_GRADLE_PROJECT_RELEASE_SIGNING_ENABLED`    | Always `"true"`                                                |
| `ORG_GRADLE_PROJECT_mavenCentralUsername`       | From secrets                                                   |
| `ORG_GRADLE_PROJECT_mavenCentralPassword`       | From secrets                                                   |
| `ORG_GRADLE_PROJECT_signingInMemoryKey`         | From secrets                                                   |
| `ORG_GRADLE_PROJECT_signingInMemoryKeyId`       | From secrets                                                   |
| `ORG_GRADLE_PROJECT_signingInMemoryKeyPassword` | From secrets                                                   |
