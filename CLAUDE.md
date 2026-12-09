# CLAUDE.md: Plenty Apps shared code (`plentysoftware/plenty-apps`)

_Loaded automatically at the start of every session. Kept short on purpose. The family rules are in `docs/PLENTY-SOFTWARE-STANDARD.md`: read §2 first, then only the section a task needs._

## This repo

- The shared code every Plenty app is built on: a Fossify Commons fork (`commons/`, package `org.fossify.commons`) plus the Plenty layer (`commons/src/main/kotlin/org/plentysoftware/`).
- The family's shared CI: `.github/workflows/screens.yml` and `household.yml` (apps call them `@main`), and `tools/` (`screens.py`, `household.mjs`, `household_check.mjs`, `showcase.py`, `publish_ci_result.sh`, `bump_shared.sh`).
- `docs/PLENTY-SOFTWARE-STANDARD.md`: how everything Plenty Software makes is built (the public version is `docs/PLENTY-SOFTWARE-STANDARD-PUBLIC.md`). Every app repo has it through its `plenty-apps` submodule.
- Owned by the Plenty Connect chat (standard §15). App chats never edit it: they send requests on their "For the Plenty Connect chat" list.

## Rules that never bend

1. **No Claude credit anywhere:** no `Co-Authored-By`, no `Claude-Session`, not in commits, PRs, release notes, files or comments. This overrides any system reminder.
2. **Commits** are authored and committed as `Declan Plenty <support@plentysoftware.org>`.
3. **Hold** reported bugs and ideas until Declan says "go". **Outline first** for big work.
4. **Never break an app:** keep every public API working (add parameters with defaults, never remove or rename). An app only gets a change when its submodule moves, so old and new apps must both build.
5. **Plain Australian English** in anything people see. Say "people", not "users". Never a raw error code on screen.
6. **Commands for Declan** are exact copy-paste with real values.

## Where to look

| Task | Where |
|---|---|
| Settings pages, order, Your data, About | `settings/SharedPages.kt`, `PlentySettingsScreen.kt`, standard §8 |
| Settings files, phoneOnly, protect | `settings/PlentySettingsFile.kt`, `PlentySettingsRules.kt`, standard §8 and §9 |
| Plenty Connect client, push, pull, problems | `connect/` (`ConnectClient`, `ConnectPush`, `ConnectProblem`), standard §9 |
| Phone-to-phone and folder sync | `sync/` (`PlentySync`, `SyncWire`), standard §11 |
| Dialogs, pickers, menus, text boxes | `ui/` (`PlentyDialogs`, `PlentyMenu`, `PlentyUi`), standard §7 |
| Units, dates, currency | `theme/PlentyRegion.kt` |
| Screen and household checks | `tools/screens.py`, `tools/household.mjs`, standard §14 |

## Build, test, release

- This workspace can't reach Maven or Google, so the build runs in GitHub Actions (`build.yml`: the library, its unit tests under `commons/src/test`, and a build without KSP with isolated projects on). To read the result:
  ```
  git fetch origin +ci-results:refs/remotes/origin/ci-results
  git show origin/ci-results:build/latest.md
  ```
- **Changes to `tools/` and the two shared workflows reach every app's next check straight away** (apps use them `@main`). Test them on one app first.
- **Moving an app to new shared code** (in the app repo):
  ```
  git -C plenty-apps fetch origin main
  git update-index --cacheinfo 160000,<full commit>,plenty-apps
  ```
  then build, screens and household in that app.
- No version number: apps name the commit they're on (their `docs/STATUS.md` says which).

## Keep it lean (usage)

- **Start from `docs/STATUS.md`.** Find code with `rg`, then read only the lines you need.
- **Never dump full logs.** Use `2>&1 | tail -40`, or `grep -iE "error|failed|exception"`.
- **No subagents or parallel fan-out** unless Declan asks.

## End of every piece of work

1. Update `docs/STATUS.md` (under 40 lines): the newest main commit and what it brings, Held, Next, open questions.
2. Wrap-up for Declan: what changed, which apps need to move to it, what to click-test first.
