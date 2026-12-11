# Generate SBOM Action

A reusable composite action that writes a [CycloneDX](https://cyclonedx.org) 1.6 SBOM of a Gradle
project: the runtime dependencies of every module that applies `maven-publish`, and not the samples,
tests or build tooling. It applies the official CycloneDX Gradle plugin through an init script, so
the project's build files need no change.

Licenses and links from the dependencies' POMs are left out, because some POMs carry malformed URLs
that fail CycloneDX schema validation. A dependency that does not resolve fails the action.

The release workflow runs it when called with `sbom: true`. Repos with their own release workflow can
call it directly.

## Inputs

| Input    | Description                             | Required | Default         |
|----------|-----------------------------------------|----------|-----------------|
| `output` | Path of the JSON file to write          | Yes      | -               |
| `name`   | Name of the root component in the SBOM  | No       | Repository name |

## Usage

Java must be set up first.

```yaml
- name: Setup Gradle
  uses: GetStream/stream-build-conventions-android/.github/actions/setup-gradle@main

- name: Generate the SBOM
  uses: GetStream/stream-build-conventions-android/.github/actions/generate-sbom@main
  with:
    output: ${{ runner.temp }}/stream-chat-android-${{ env.VERSION }}.cdx.json
```

The CycloneDX plugin is downloaded from the Gradle Plugin Portal when the action runs, so run it in a
job that holds no signing key or publishing credentials.
