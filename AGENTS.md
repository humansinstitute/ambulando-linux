# Ambulando Linux Agent Instructions

Ambulando Linux is the desktop client for Linux. It is a Kotlin Compose Desktop application. **Omarchy is the first supported target; Ubuntu is second.** This file is the root contract. Nested `AGENTS.md` files in `core/`, `desktop/`, `integration/` and `packaging/` add rules for their directory; read the root file and the nested file for any path you touch. Where they differ, the nested file governs its directory and this file governs everything else.

## Product position and references

- **Scope:** Linux only. Do not add Windows, macOS, Android or iOS targets here.
- **Functional reference:** the Mac app in `~/code/ambulando/native-ip` (SwiftUI, repository `humansinstitute/ambulando-swift`). Match its behaviour and information architecture; do not copy Swift code.
- **Shared logic:** the Android JVM `core` module in `~/code/ambulando/android/core` (plain Kotlin/JVM 21, no `android.*` imports). Consume it read-only as a pinned dependency (composite build of a recorded commit, or a published artefact), never by copying source. Verify each package you rely on with its tests at the pin (see `core/AGENTS.md` and `docs/android-core-reuse.md`).
- **Authority:** NStack owns shared records, revisions, storage, permissions and sync. Autopilot is the agent runtime. Ambulando owns its application formats and business rules. Tower is the former name of NStack; keep exact historical paths and identifiers until verified renamed.
- **Architecture reference:** `docs/architecture.md` summarises the Wingman Suite architecture whiteboard and records the version read. Re-read the latest saved whiteboard before any change to component responsibilities or shared contracts, and report material conflicts instead of resolving them silently.
- **Siblings are read-only:** never edit `android`, `native-ip`, `sol` or other sibling repositories from this one. Propose changes to their owners.

## Repository layout

| Path | Purpose |
| --- | --- |
| `core/` | Portable, UI-free Kotlin/JVM logic: identity, NStack client, sync, local store |
| `desktop/` | Compose Desktop application and UI |
| `integration/` | Linux desktop integration: portals, keyring, notifications, URL handlers |
| `packaging/` | Omarchy (Arch) and Ubuntu packaging and release |
| `docs/` | Reusable tracked documentation only |
| `tmp/docs/handoffs/` | Ignored operational records (see below) |

## Operational records

Worker briefs, handoffs, run-specific evidence and device records go only in Git-ignored `tmp/docs/handoffs/` or the authorised task/doc/file surface. Before writing one, run `git check-ignore -v tmp/docs/handoffs/<file>` and confirm `git ls-files tmp` is empty. Never force-add them. Reusable product docs and code stay tracked and use generic device examples, not private hostnames, addresses or keys.

## Git workflow

- Work on `main` unless told otherwise. `main` is the tested state: before committing, inspect the full worktree and include all non-ignored software and reusable documentation.
- Assume other agents change this repository concurrently. Do not revert, reset, rebase or overwrite changes you do not understand. Never force-push.
- Use Conventional Commits 1.0.0 (`<type>[scope]: <description>`) with descriptive messages. Do not add AI authorship or co-author trailers.
- After pushing, verify the remote: `git ls-remote origin refs/heads/main` must equal `git rev-parse HEAD`.
- Never commit secrets: keys, keystores, `.env`, tokens or signing material.

## Product rules inherited from the other clients

- **Local-first:** UI observes local state only. Rendering, navigation and editing never wait for network, grants or cryptography.
- **E1 sync:** every enabled workspace syncs independently. Scope data, keys, grants, cursors and queued writes to server origin, account signer, application namespace and workspace ID. Commit each local edit and its outbox entry in one SQLite transaction. Verify and decrypt protected records in background sync; encrypt and sign before each send or retry. Fail closed when keys or grants are missing or invalid; never send plaintext or downgrade protection.
- **Cryptography:** use the established libraries named by the project (secp256k1 and BouncyCastle as in Android `core`, and the NStack/Nostr tooling). If unsure which library to use, ask; do not hand-roll cryptography or hardcode keys, hosts or identities.
- **NStack contract boundary:** use verified existing contracts. Before proposing an NStack endpoint or shared-contract change, read the installed `wingman-be-free-platform` skill and its `references/pluggable-app-boundary.md`. Source presence does not prove live availability.
- Before designing or reviewing Ambulando changes, read the installed `building-on-ambulando` skill.

## Build and verification

- JDK 21 toolchain, matching Android `core`. Build with the wrapper only: `./gradlew build` runs every module's tests headless. `docs/build-and-test.md` lists the checks and how to run them.
- The version has one source: `ambulando.version` and `ambulando.build` in `gradle.properties`. Raise `ambulando.build` for every change delivered to a target; `install.sh` refuses to downgrade.
- Do not claim a feature works without running it. Distinguish source-complete, tested locally, and verified on a real Omarchy or Ubuntu target.
- Build work requires an Opus 5.5 worker. Bootstrap and documentation work does not.

## Environment hygiene

- Before a large build, test checkout, VM or emulator, run `~/.local/bin/disk-guard preflight` if installed. Exit 75 means under 100 GiB free: defer, clean up your own outputs and recheck.
- Before declaring build or test work complete, remove the disposable outputs the task created (build trees, test results, VM images, scratch downloads) and shut down task-owned processes and devices. Preserve source, signing material, release deliverables and anything used by concurrent work. Report disk space before and after.
- Name disposable task-owned test VMs or devices `WMTemp-<unique-task-id>`; never use that prefix for anything persistent.
- Temporary Git worktrees live under `~/.worktrees/ambulando/<repo>-<task-id>/`, not under `~/code/ambulando/`. Remove a task's linked checkout with `git worktree remove` after its changes are merged, after checking for staged, unstaged, untracked and ignored files. Never delete a branch as part of cleanup.

## Targets and access

Test only on Omarchy or Ubuntu machines that appear in an existing, authorised inventory. Do not scan networks, guess hosts or reuse credentials from elsewhere. If no inventory entry exists, report that as a blocker.

## Verifying this file

- `test -f AGENTS.md core/AGENTS.md desktop/AGENTS.md integration/AGENTS.md packaging/AGENTS.md`
- `git check-ignore -q tmp/docs/handoffs/x` exits 0
- Each nested file begins with its own distinct `# ... Agent Instructions` heading and a `Verify:` section.
