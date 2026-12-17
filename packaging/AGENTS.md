# Packaging and Release Agent Instructions

`packaging/` holds how Ambulando Linux is built into installable artefacts and released. Read the root `AGENTS.md` first.

## Rules for this directory

- **Order of targets:** Omarchy (Arch-based, installs through pacman or an AUR style package) first, Ubuntu (a `.deb`) second. Do not start Ubuntu packaging before an Omarchy package installs and launches on a real authorised target.
- **Reproducible and scriptable.** Every artefact is produced by a checked-in script or build file from a clean checkout. No step depends on a developer's home directory, IDE or hand edits.
- **Declare runtime dependencies explicitly**, including the JDK or bundled runtime, the secret service and the portal packages that `integration/` needs. State which runtime strategy (bundled JRE or system JDK 21) each package uses.
- **Versioning:** the version comes from one source. Every release has a strictly higher version than the last. Never reuse or overwrite a released version.
- **Signing material is never committed.** Keys, keystores and passphrases stay outside the repository and are used only through an approved signer. Never substitute another identity or a test key for a release, and never export keys to make a build succeed.
- **Release evidence:** record checksums (SHA-256) of each artefact and verify the downloaded public bytes match before calling a release published. Source pushed, artefact built, artefact installed on a target and artefact released are separate statuses; report only what has evidence.
- **Build output stays out of Git:** write to `packaging/out/` or a temporary directory, both ignored. Remove disposable outputs and task-owned VMs or containers when finished, and report disk before and after.
- **Install tests** run only on Omarchy or Ubuntu targets that appear in an authorised inventory. Report the exact target and version tested, never a guess.

## Verify

- `git check-ignore -q packaging/out/x` exits 0 and `git ls-files packaging/out` is empty.
- `grep -rEIn --exclude=AGENTS.md 'BEGIN (RSA|EC|OPENSSH|PGP) PRIVATE|nsec1' packaging` prints nothing.
- Each release note lists artefact names, versions, SHA-256 sums, the target and result of the install test, and the runtime dependency list.
