# Allure Launch Action

A reusable composite action that starts an Allure TestOps launch through the repository's `allure_launch` fastlane lane. Run [setup-ruby](../setup-ruby) first.

## Inputs

| Input          | Description                                   | Required | Default |
|----------------|-----------------------------------------------|----------|---------|
| `allure-token` | Allure TestOps token                          | Yes      |         |
| `cron`         | Whether the launch belongs to a scheduled run | No       | `false` |

## Usage

```yaml
- name: Setup Ruby
  uses: GetStream/stream-build-conventions-android/.github/actions/setup-ruby@main

- name: Launch Allure TestOps
  uses: GetStream/stream-build-conventions-android/.github/actions/allure-launch@main
  with:
    allure-token: ${{ secrets.ALLURE_TOKEN }}
```
