# Constraints

Last reviewed: 2026-11-29 by @Agent

## Floor (always enforced)

- No new suppression comments: `@ts-ignore`, `eslint-disable`, `# noqa`, `# type: ignore`
- No unimplemented stubs: `throw new Error("Not implemented")`, empty `catch {}`
- No skipped or deleted tests without a reason in the commit message
- No secrets in source
- This file does not get weakened to make a change pass

## Enforced with numbers

| Dimension | Rule | Checked by | Runs at |
|-----------|------|-----------|---------|
| Performance | Projector INP ≤ 500ms | Manual profiling | task end |
| Performance | Catalogue Load Time ≤ 2s | Manual profiling | task end |

Every row names the command that produces the verdict.

## Measured, not yet enforced

| Metric | Today | Direction |
|--------|-------|-----------|
| Home Load Time | 5-8s | must not grow |
| Catalogue Load Time | 4-6s | must not grow |

## Exceptions

| ID | Rule | Path | Reason | Owner | Expires |
|----|------|------|--------|-------|---------|
| E1 | Load Time | `MainActivity` | Legacy provider bottleneck | @Agent | 2026-12-31 |
