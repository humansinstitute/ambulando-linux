# Linux desktop integration

Adapters between Ambulando and the Linux desktop. Each has a fake for the automated tests; real-session checks are recorded here with their target and date, as `integration/AGENTS.md` requires.

| Adapter | What it does | Real-session checks |
| --- | --- | --- |
| `XdgPaths` | XDG base directories with the spec's fallbacks | Ubuntu 24.04 container and sway VM (M1A) |
| `PlatformProbe` | Distribution, session type, desktop and XWayland detection | Ubuntu 24.04 container and sway VM (M1A). Not on Omarchy |
| `ColorSchemePortal` | Light or dark preference from the XDG desktop portal | Not yet: no portal was reachable in the M1A sessions |
| `FilePreferencesStore` | Atomic preferences file with damaged-file recovery | Ubuntu 24.04 sway VM (M1A restart restore) |
| `secrets.SecretService`, `KeyringIdentity` | The identity vault secret and trusted session key as freedesktop Secret Service items, through libsecret's `secret-tool` | Ubuntu 24.04.5 arm64 container with gnome-keyring 46, and the installed app in an Ubuntu 24.04.5 sway VM, 2026-12-17 (below). Not on Omarchy |

## Secret Service

Ambulando keeps two items per data directory, both labelled and found by the attributes `application=studio.otherstuff.ambulando.linux`, `ambulando-profile=<random ID kept in the identity directory>` and `ambulando-purpose`:

- `vault-secret`: the per-install secret that, with the PIN, opens the sealed vault (`identity/vault.json`).
- `session-key`: the unlocked session, so Ambulando stays unlocked across restarts until Lock, as on the Mac. Lock deletes it.

Secrets travel only over the `secret-tool` process's standard input and output, base64-encoded, never as arguments or environment variables. Every store is read back before it counts.

It fails closed. If the client is missing, no session bus is reachable or no Secret Service provider is installed, the import screen says so and nothing is created; no file holds a secret instead. Once a vault secret has been stored, its absence is reported as "keyring unavailable", so a vault is never paired with a newly generated secret.

A locked keyring is never read as a missing item. libsecret's `secret-tool lookup` exits 1 with no message both when no item matches and when the matching item is in a locked collection whose unlock prompt was dismissed; `secret-tool clear` likewise skips a locked item silently. After either answer, Ambulando runs `secret-tool search` without `--unlock`, which lists matching items (locked or not) without a prompt and without reading a locked secret. An item that exists is reported as "keyring locked": the vault secret store refuses, the session store leaves the identity locked (so the PIN is asked and the vault then refuses until the keyring is unlocked), and a Lock whose session item could not be deleted says so while its revocation marker keeps blocking it. Nothing is stored or replaced while the keyring is locked. The data directory (`$XDG_DATA_HOME/ambulando`) and the identity directory are mode 0700.

Runtime packages: Omarchy or Arch `libsecret gnome-keyring`; Ubuntu `libsecret-tools gnome-keyring`. Any Secret Service provider works (for example KWallet's), but only gnome-keyring has been checked.

### Checks run on 2026-12-17 (Ubuntu 24.04.5 arm64 container, gnome-keyring 46, OpenJDK 21)

- `SecretServiceLiveTest` with a real, throwaway gnome-keyring in a private D-Bus session: store and lookup over standard input and output; import of a throwaway key, unlock from the stored session after a restart, Lock, then a PIN unlock. No item was left behind.
- The same test with no session bus: probe reports unavailable, import is refused and no vault or marker file is written.
- The installed app on a session bus with no Secret Service provider: the import screen shows "The desktop keyring is not available" with the D-Bus error.

In an Ubuntu 24.04.5 sway VM, the installed build 2 imported a throwaway key into a throwaway gnome-keyring (two items), stayed unlocked across a restart, and after Lock needed the PIN on the next start (session item removed). A sway session started without a login manager is still not a full desktop session: these build 2 checks did not cover a keyring unlocked by a login manager, the keyring's unlock prompt, or Omarchy. The unlock prompt was checked for build 3 (below). See `docs/build-and-test.md` for how to run the live test.

### Checks run on 2026-12-17 for build 3 (Ubuntu 24.04.5 arm64 sway VM, gnome-keyring 46.1, libsecret 0.21.4)

- `secret-tool` with a throwaway login keyring locked over D-Bus and its unlock prompt cancelled: `lookup` of an existing item and of a missing one both exit 1 with no message; `search` without `--unlock` lists the existing item without a prompt or its secret; `clear` exits 1 with no message and leaves the item; `store` reports "Cannot create an item in a locked collection". After unlocking again the item was unchanged.
- The installed build 3 app with that keyring locked: the start prompt cancelled leaves the identity locked; a PIN unlock with the prompt cancelled is refused with the identity kept and the vault file and items unchanged; once the keyring is unlocked the app opens from its stored session. Lock with the keyring locked reports that the session item could not be deleted, and the next start asks for the PIN and removes the stale item.
- `SecretServiceLiveTest` against a real gnome-keyring passed, and with no session bus reachable every path failed closed. On a machine with a systemd user bus, unset `XDG_RUNTIME_DIR` as well as `DBUS_SESSION_BUS_ADDRESS` for the fail-closed case, or libsecret finds the bus at `$XDG_RUNTIME_DIR/bus`.

These checks do not cover a keyring unlocked by a login manager or Omarchy.

### Known limitation

The availability probe is a lookup. On a desktop where D-Bus starts gnome-keyring on demand but no keyring has been unlocked, it reports the keyring as available. An import then fails at the store step with "keyring unavailable" rather than showing the warning in advance. Nothing is written in either case.
