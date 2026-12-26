# Status

Coordinator: the main chat. Updated after every merge.
Updated: 25 December 2026, 23:51

| Task | State | Who | Branch |
|---|---|---|---|
| Base project and contracts | done, builds and tests pass | coordinator | main |
| 1 Decision engine | adapted to contracts v2, 2 of 61 tests failing, being fixed | subagent | t1-engine |
| 1b Independent decision tests | done, being adapted | Codex, subagent | t1-engine |
| 2 Rules, first four apps | running | subagent | t2-rules |
| 3 Rules, other five apps | waits for 2 | not started | |
| 4 Watcher service | running | subagent | t4-service |
| 5 Overlays | written, waiting for the engine to build | subagent | t5-overlays |
| 6 Greyscale | running | subagent | t6-greyscale |
| 7 Storage and edits | running, a frozen test is being fixed | subagent | t7-storage |
| 8 Interface | running | subagent | t8-interface |
| 9 Lab apps | builds, not run yet | Codex | t9-lab |
| 10 Screen inspector | fixed after review, needs a new build once the engine is in | Codex | t10-inspector |
| 11 Join together | first draft by Codex, final by coordinator | Codex | t11-join |
| 12 Adversarial review | waits for 11 | many reviewers | |

Contracts v2 (branch `contracts-v2`) came from the design review in `D:/AndroidDev/codex-out/codex-design-review.md`. It reaches `main` with the adapted engine.

## How to resume

1. Read this file, the plan in `docs/superpowers/plans/`, and `git log --all --oneline`.
2. Subagent and Codex worktrees are in `D:/AndroidDev/wt/`. The four chats started at 23:34 failed before doing anything, so subagents took over their tasks. New chats can only be started in direct reply to Liam.
3. Codex: `/d/AndroidDev/codex-run.sh <worktree> <prompt file>`. It writes code only. The coordinator builds and commits. Reports land in `D:/AndroidDev/codex-out/`.
4. Build only with `tools/gw.sh`. The virtual phone is `dimmer36`, with its files in `D:/AndroidDev/avd`.
5. Merge order: 1, 7, 2, 6, 5, 4, 8, 10, 9. Read each diff and run the tests before merging. Push `main` after each merge.

## Liam's instructions

- Core first: blocking, greyscale, wait, limits. Every app customizable, and all at once.
- Clean, plain, high-end interface. No slop. Take the time needed.
- Don't trim features to satisfy Play Store rules.
- Keep many agents working, check every 30 minutes, continue at 4AM by itself.
- Finish with an adversarial review of everything.
