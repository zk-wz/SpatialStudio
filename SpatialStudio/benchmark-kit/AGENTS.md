# :benchmark-kit

## Responsibilities

Deploy the APK's `benchmark-kit/` assets atomically and idempotently to `spatial-benchmarks/` under the guest home directory. Return a guest installation command that the user can copy.

## Boundaries

- Do not run a guest shell, pacman, or benchmarks.
- Never overwrite the user's `results/`, `work/`, or `.cache/`.
- Do not depend on Android APIs. `:app` supplies asset access and the home path.

## Tests

`:benchmark-kit:test` covers recursive deployment, updates, executable bits, and rejection of path traversal.
