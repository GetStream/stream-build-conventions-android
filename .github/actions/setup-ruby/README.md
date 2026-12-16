# Setup Ruby Action

A reusable composite action that sets up Ruby and installs the Gemfile dependencies with bundler caching, for fastlane.

## Inputs

| Input           | Description                                                  | Required | Default  |
|-----------------|--------------------------------------------------------------|----------|----------|
| `ruby-version`  | Ruby version to install                                      | No       | `3.3.14` |
| `bundler-cache` | Whether to run `bundle install` and cache the installed gems | No       | `true`   |

## Usage

```yaml
- name: Setup Ruby
  uses: GetStream/stream-build-conventions-android/.github/actions/setup-ruby@main
```
