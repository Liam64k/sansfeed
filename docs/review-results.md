# What became of the final reviews

Four reviewers and Codex attacked the finished app on 26 December 2026, and Codex then attacked the fixes. The reviews wrote 38 failing or checking tests, plus 13 for the fixes. This lists how they stand on `main`. The tests themselves are on the branches `final-a` to `final-e`.

26 of the first 38 pass. 11 of the 13 later ones pass and are part of the normal tests. The rest:

| Test | Why it still fails |
|---|---|
| Not now never calls a section blocked | Fixed. The test looks for the old words, the cover now says "paused" and has an Open button |
| Nothing is left after removing all data, even if Undo is tapped | Fixed on screen: the Undo message goes away. The test skips the screen |
| Grey that failed to start once is tried again | Fixed in the watcher, which asks again after 5 seconds. The test only looks at the greyscale part |
| Opening For You after its wait; For You allowed while Home feed is blocked | Decided: For You is part of X's home feed, and the app says so |
| Grey only in short videos with the starting settings | Decided: the app says there is nothing to turn grey while they are blocked |
| For You in every language | Known gap, and the app says so |
| A shorter "Open for" applies at once | Rejected: what is already open stays open for as long as promised |
| A blocked section however the app was opened | Known gap: a Facebook story opened directly has no area to cover |
| Two controlled apps in split screen (2 tests) | Known gap: only the half in use is blocked and counted |
| Greyscale asks the phone nothing while starting | Rejected: a small cost once at start |
| Back on a read that changed meanwhile (fixes) | Accepted risk, or playing videos would never be left |
| An unlock returning after the service stops, removal and Undo (fixes) | Rejected: needs three rare things at once |
