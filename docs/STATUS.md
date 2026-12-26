# Status

Coordinator: the main chat. Updated after every merge.
Updated: 25 December 2026, 23:40

| Task | State | Who | Branch |
|---|---|---|---|
| Base project and contracts | done, builds and tests pass | coordinator | main |
| 1 Decision engine | running | subagent | t1-engine |
| 1b Independent decision tests | running | Codex | codex-engine-tests |
| 2 Rules, first four apps | running | chat "rules" | its own worktree |
| 3 Rules, other five apps | waits for 2 | not started | |
| 4 Watcher service | running | chat "service" | its own worktree |
| 5 Overlays | running | subagent | t5-overlays |
| 6 Greyscale | running | chat "greyscale" | its own worktree |
| 7 Storage and edits | running | subagent | t7-storage |
| 8 Interface | running | chat "interface" | its own worktree |
| 9 Lab apps | running | Codex | t9-lab |
| 10 Screen inspector | running | Codex | t10-inspector |
| 11 Join together | waits for 1 to 8 | coordinator | |
| 12 Adversarial review | waits for 11 | many reviewers | |

## How to resume

1. Read this file, the plan in `docs/superpowers/plans/`, and `git log --all --oneline`.
2. Subagent and Codex worktrees are in `D:/AndroidDev/wt/`. The four chats use app-made worktrees.
3. Codex: `/d/AndroidDev/codex-run.sh <worktree> <prompt file>`. It writes code only. The coordinator builds and commits. Reports land in `D:/AndroidDev/codex-out/`.
4. Build only with `tools/gw.sh`. The virtual phone is `dimmer36`, with its files in `D:/AndroidDev/avd`.
5. Merge order: 1, 7, 2, 6, 5, 4, 8, 10, 9. Read each diff and run the tests before merging. Push `main` after each merge.

## Liam's instructions

- Core first: blocking, greyscale, wait, limits. Every app customizable, and all at once.
- Clean, plain, high-end interface. No slop. Take the time needed.
- Don't trim features to satisfy Play Store rules.
- Keep many agents working, check every 30 minutes, continue at 4AM by itself.
- Finish with an adversarial review of everything.
