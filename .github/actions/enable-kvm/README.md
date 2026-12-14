# Enable KVM Action

A reusable composite action that gives the runner user access to `/dev/kvm`, so the Android emulator runs hardware accelerated. Linux runners only.

## Usage

```yaml
- name: Enable KVM
  uses: GetStream/stream-build-conventions-android/.github/actions/enable-kvm@main
```
