#!/usr/bin/env python3
"""Ambulando Linux artefact viewer: one sandboxed WebKitGTK 6.0 window for one HTML artefact.

This process renders untrusted artefact content only; Ambulando's own interface stays in Compose. The app
(JVM) starts it with `python3 -I`, writes one JSON spec line on stdin and reads JSON event lines on stdout.
The page gets no bridge, signer, URL, storage or network. The process ends when stdin closes (app exit,
crash, lock, account or workspace change), when the app sends {"cmd":"close"}, when its parent process
changes, or when the window is closed.

Fail closed: the viewer refuses to show anything if the spec is not protocol 2, if the document does not start
with the required Content-Security-Policy, if the WebKit content filter cannot be installed, if bubblewrap is
missing, if the WebKit sandbox has been disabled through the environment, if a blank page shows that the web
process is not actually sandboxed (own mount, network and PID namespaces, seccomp, no access to the app's
pipes), or if the web process ends. Every web process is checked again once the artefact has loaded.

The app's pipes are moved to private close-on-exec descriptors before WebKit starts, and standard input and
output become /dev/null, so WebKit's helper processes never inherit the channel to the app.

Layers (matching the Mac WKWebView host and Android SandboxedHtml):
  nonPersistent data store     -> WebKit.NetworkSession.new_ephemeral(), local storage and databases off
  WKContentRuleList no-network -> WebKit.UserContentFilterStore with CONTENT_FILTER (same JSON format, plus file:)
  decidePolicyFor/createWebView-> decide-policy (navigation, new window, sub-resources) and create -> refuse
  CSP meta in the document     -> built by the app (ArtefactHostPolicy.document) and checked here
WebKitGTK runs the web process in a bubblewrap sandbox with seccomp.

Modes: no argument = viewer; --check = report whether the viewer can run here (JSON, no window);
--selftest MS = test only: after loading, wait MS milliseconds, read window.__probe of a synthetic probe page,
report it with the sandbox namespaces, then close. --selftest never loosens any protection.
"""
import json
import os
import shutil
import sys
import tempfile

PROTOCOL = 2
APP_ID = "studio.otherstuff.ambulando.ArtefactHost"
MAX_SPEC = 16 * 1024 * 1024
MAX_URL = 2048
MAX_TITLE = 200

# Byte-identical to ArtefactHostPolicy.CSP (core/) and the Mac/Android/sol artefact CSP; tests compare them.
CSP = ("default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:; "
       "connect-src 'none'; media-src data: blob:; frame-src 'none'; child-src 'none'; object-src 'none'; form-action 'none'; base-uri 'none'")
DOCUMENT_PREFIX = ('<!doctype html><html><head><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="'
                   + CSP + '">')

# WebKit content-blocker rules (the Mac WKContentRuleList format): the installed-napplet no-network list plus file:.
# data:, blob: and about: stay available for inline content.
CONTENT_FILTER_ID = "ambulando-artefact-no-network-v1"
CONTENT_FILTER = json.dumps([
    {"trigger": {"url-filter": "^https?://"}, "action": {"type": "block"}},
    {"trigger": {"url-filter": "^wss?://"}, "action": {"type": "block"}},
    {"trigger": {"url-filter": "^ftp://"}, "action": {"type": "block"}},
    {"trigger": {"url-filter": "^file:"}, "action": {"type": "block"}},
], separators=(",", ":"))

# Environment variables that weaken or redirect WebKit; the app never passes them and the viewer refuses them.
UNSAFE_ENV_PREFIXES = ("WEBKIT_", "LD_", "PYTHON", "GI_TYPELIB_PATH", "GTK_MODULES", "GTK_PATH", "GIO_EXTRA_MODULES")

SETTINGS = {
    # Script on; everything that reaches outside the page off.
    "enable-javascript": True,
    "enable-javascript-markup": True,
    "javascript-can-open-windows-automatically": False,
    "javascript-can-access-clipboard": False,
    "allow-file-access-from-file-urls": False,
    "allow-universal-access-from-file-urls": False,
    "allow-top-navigation-to-data-urls": False,
    "allow-modal-dialogs": False,
    "enable-developer-extras": False,
    "enable-html5-local-storage": False,
    "enable-html5-database": False,
    "enable-page-cache": False,
    "enable-hyperlink-auditing": False,
    "enable-webrtc": False,
    "enable-media-stream": False,
    "enable-encrypted-media": False,
    "enable-back-forward-navigation-gestures": False,
    "enable-site-specific-quirks": False,
    "media-playback-requires-user-gesture": True,
    # Console messages must never reach the event channel the app reads.
    "enable-write-console-messages-to-stdout": False,
}
# A setting the running WebKit lacks is only acceptable if it is absent because the feature no longer exists.
REQUIRED_SETTINGS = {"enable-javascript", "javascript-can-open-windows-automatically", "allow-file-access-from-file-urls",
                     "allow-universal-access-from-file-urls", "enable-html5-local-storage", "enable-developer-extras",
                     "enable-write-console-messages-to-stdout"}

# Namespaces every web process must have to itself, and the seccomp mode it must run in (2 = filter).
REQUIRED_NAMESPACES = ("mnt", "net", "pid")
REQUIRED_SECCOMP = "2"
# The blank page loaded first so the web process can be inspected before any artefact content reaches it.
BLANK = "<!doctype html><html><head><meta charset=\"utf-8\"></head><body></body></html>"

# The channel to the app: private descriptors set up by private_channel(); None in --check mode.
CHANNEL = {"in": None, "out": None}


def private_channel():
    """Moves the app's pipes off fds 0 and 1 so no child (WebKit, bubblewrap) inherits them."""
    proto_in = os.dup(0)  # os.dup returns non-inheritable (close-on-exec) descriptors
    proto_out = os.dup(1)
    null = os.open(os.devnull, os.O_RDWR)
    os.dup2(null, 0)
    os.dup2(null, 1)
    os.close(null)
    CHANNEL["in"] = proto_in
    CHANNEL["out"] = os.fdopen(proto_out, "w", buffering=1, encoding="utf-8")
    sys.stdout = open(os.devnull, "w")  # stray library prints go nowhere


def emit(event, **fields):
    fields["event"] = event
    try:
        out = CHANNEL["out"] or sys.stdout
        out.write(json.dumps(fields, separators=(",", ":")) + "\n")
        out.flush()
    except (BrokenPipeError, OSError):
        os._exit(0)  # the app is gone; nothing to report to


def fail(message, code=2):
    emit("error", message=message)
    sys.exit(code)


def unsafe_environment():
    return sorted(k for k in os.environ if k.startswith(UNSAFE_ENV_PREFIXES))


def load_gi():
    import gi
    gi.require_version("Gtk", "4.0")
    gi.require_version("WebKit", "6.0")
    from gi.repository import Gio, GLib, Gtk, WebKit
    return Gio, GLib, Gtk, WebKit


def sandbox_can_start():
    """True if bubblewrap can create the namespaces WebKit's web process sandbox needs; otherwise bubblewrap's reason.

    Some systems block this by policy, for example Ubuntu 24.04, whose AppArmor setting
    kernel.apparmor_restrict_unprivileged_userns denies unprivileged user namespaces to programs without a profile.
    WebKit then cannot start a web process at all, so the viewer must report itself unavailable.
    """
    import subprocess
    command = [shutil.which("bwrap"), "--unshare-user-try", "--unshare-pid", "--unshare-net", "--unshare-uts",
               "--die-with-parent", "--ro-bind", "/", "/", "--proc", "/proc", "--dev", "/dev", "true"]
    try:
        result = subprocess.run(command, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE,
                                timeout=10, close_fds=True)
    except (OSError, subprocess.TimeoutExpired) as e:
        return str(e)[:300]
    if result.returncode == 0:
        return True
    return (result.stderr.decode("utf-8", "replace").strip() or f"bwrap exited with {result.returncode}")[:300]


def check():
    """--check: can the viewer run here? Prints one JSON object; exit 0 when it can."""
    report = {"ok": False}
    try:
        _, _, Gtk, WebKit = load_gi()
        report["webkit"] = f"{WebKit.get_major_version()}.{WebKit.get_minor_version()}.{WebKit.get_micro_version()}"
        report["gtk"] = f"{Gtk.get_major_version()}.{Gtk.get_minor_version()}.{Gtk.get_micro_version()}"
    except (ImportError, ValueError) as e:
        report["problem"] = "webkit"
        report["detail"] = str(e)[:300]
        print(json.dumps(report))
        return 3
    report["bwrap"] = shutil.which("bwrap") is not None
    report["dbus_proxy"] = shutil.which("xdg-dbus-proxy") is not None
    report["display"] = bool(os.environ.get("WAYLAND_DISPLAY") or os.environ.get("DISPLAY"))
    report["unsafe_env"] = unsafe_environment()
    report["sandbox"] = sandbox_can_start() if report["bwrap"] else None
    if not report["bwrap"]:
        report["problem"] = "bwrap"
    elif report["sandbox"] is not True:
        report["problem"] = "sandbox"
        report["detail"] = report["sandbox"]
    elif report["unsafe_env"]:
        report["problem"] = "environment"
    elif not report["display"]:
        report["problem"] = "display"
    else:
        report["ok"] = True
    print(json.dumps(report))
    return 0 if report["ok"] else 3


LEFTOVER = []


class Refused(Exception):
    """The viewer cannot show the artefact safely; nothing is rendered."""


def read_spec():
    """Unbuffered read of the first line, so later command lines stay visible to the GLib stdin watch."""
    buf = b""
    while b"\n" not in buf:
        chunk = os.read(CHANNEL["in"], 1 << 16)
        if not chunk:
            break
        buf += chunk
        if len(buf) > MAX_SPEC:
            fail("spec too large")
    line, _, rest = buf.partition(b"\n")
    LEFTOVER.extend(part for part in rest.split(b"\n") if part.strip())
    if not line:
        fail("no spec on stdin")
    try:
        spec = json.loads(line)
    except ValueError:
        fail("spec is not JSON")
    document = spec.get("document") if isinstance(spec, dict) else None
    if not isinstance(spec, dict) or spec.get("protocol") != PROTOCOL or not isinstance(document, str):
        fail("unsupported spec")
    if not document.startswith(DOCUMENT_PREFIX):
        fail("document lacks the required Content-Security-Policy")
    title = spec.get("title") if isinstance(spec.get("title"), str) else "Artefact"
    spec["title"] = "".join(ch for ch in title if ch.isprintable())[:MAX_TITLE] or "Artefact"
    return spec


class Host:
    def __init__(self, app, spec, modules, selftest_ms):
        self.Gio, self.GLib, self.Gtk, self.WebKit = modules
        WebKit = self.WebKit
        self.app = app
        self.spec = spec
        self.selftest_ms = selftest_ms
        self.loaded = False
        self.closed = False
        self.refused = 0
        # "probe": the blank page is loading; "content": the artefact is loading or shown.
        self.phase = "probe"
        # Programmatic loads still to be let through decide-policy (each load_html asks once for about:blank).
        self.allowed_loads = 0
        self.verified = None
        self.filter_dir = tempfile.mkdtemp(prefix="ambulando-artefact-filter-")
        self.session = WebKit.NetworkSession.new_ephemeral()
        self.session.connect("download-started", self.on_download)
        self.ucm = WebKit.UserContentManager()
        self.settings = WebKit.Settings()
        missing = []
        for key, value in SETTINGS.items():
            try:
                self.settings.set_property(key, value)
            except TypeError:
                missing.append(key)
        if REQUIRED_SETTINGS.intersection(missing):
            raise Refused("WebKit lacks required settings: " + ",".join(sorted(REQUIRED_SETTINGS.intersection(missing))))
        self.view = WebKit.WebView(network_session=self.session, user_content_manager=self.ucm, settings=self.settings)
        self.view.connect("decide-policy", self.on_decide_policy)
        self.view.connect("create", self.on_create)
        self.view.connect("permission-request", self.on_permission)
        self.view.connect("context-menu", lambda *_: True)  # no Open Link, Inspect or Download items
        self.view.connect("web-process-terminated", self.on_terminated)
        self.view.connect("load-changed", self.on_load_changed)
        self.window = self.Gtk.ApplicationWindow(application=app, title=f"{spec['title']} — Ambulando")
        self.window.set_default_size(960, 720)  # a hint only; tiling compositors decide
        self.window.set_child(self.view)
        self.window.connect("close-request", self.on_close_request)
        self.window.present()
        emit("ready", webkit=f"{WebKit.get_major_version()}.{WebKit.get_minor_version()}.{WebKit.get_micro_version()}",
             display=type(self.window.get_display()).__name__, unavailable_settings=missing)
        store = WebKit.UserContentFilterStore.new(self.filter_dir)
        store.save(CONTENT_FILTER_ID, self.GLib.Bytes.new(CONTENT_FILTER.encode()), None, self.on_filter_saved)

    def on_filter_saved(self, store, result):
        try:
            content_filter = store.save_finish(result)
        except self.GLib.Error as e:
            emit("error", message=f"content filter unavailable: {e.message}"[:300])
            self.close("filter-unavailable")  # fail closed: never load unfiltered
            return
        self.ucm.add_filter(content_filter)
        # A blank page first: it starts the web process, which is inspected before any artefact content reaches it.
        self.load(BLANK)

    def load(self, html):
        self.allowed_loads += 1
        # base_uri None: the document loads as about:blank with an opaque origin.
        self.view.load_html(html, None)

    def refuse_unverified(self, problem):
        emit("error", message=f"web content sandbox not verified: {problem}"[:300])
        self.close("sandbox-unverified")

    def on_load_changed(self, view, load_event):
        if load_event != self.WebKit.LoadEvent.FINISHED or self.closed:
            return
        if self.phase == "probe":
            problem, report = verify_sandbox()
            if problem:
                self.refuse_unverified(problem)
                return
            self.verified = report
            self.phase = "content"
            self.load(self.spec["document"])
            return
        if not self.loaded:
            # Check again with the content in place, in case WebKit started another web process for it.
            problem, _ = verify_sandbox()
            if problem:
                self.refuse_unverified(problem)
                return
            self.loaded = True
            emit("loaded")
            if self.selftest_ms is not None:
                self.GLib.timeout_add(self.selftest_ms, self.read_probe)

    def on_decide_policy(self, view, decision, kind):
        P = self.WebKit.PolicyDecisionType
        if kind in (P.NAVIGATION_ACTION, P.NEW_WINDOW_ACTION):
            action = decision.get_navigation_action()
            uri = action.get_request().get_uri() or ""
            if (kind == P.NAVIGATION_ACTION and not self.loaded and self.allowed_loads > 0 and uri == "about:blank"
                    and not action.is_user_gesture()):
                self.allowed_loads -= 1
                decision.use()
                return True
            self.refused += 1
            emit("navigation-refused", url=uri[:MAX_URL], new_window=kind == P.NEW_WINDOW_ACTION,
                 user_gesture=bool(action.is_user_gesture()))
            decision.ignore()
            return True
        if kind == P.RESPONSE and (not decision.is_main_frame_main_resource() or self.loaded):
            decision.ignore()
            return True
        decision.use()
        return True

    def on_create(self, view, action):
        emit("popup-refused", url=(action.get_request().get_uri() or "")[:MAX_URL])
        return None

    def on_permission(self, view, request):
        emit("permission-denied", kind=type(request).__name__[:64])
        request.deny()
        return True

    def on_download(self, session, download):
        emit("download-refused")
        download.cancel()

    def on_terminated(self, view, reason):
        emit("web-process-terminated", reason=int(reason))
        self.close("web-process-terminated")

    def on_close_request(self, *_):
        if not self.closed:
            self.closed = True
            emit("closed", reason="window")
            self.cleanup()
            self.app.quit()
        return False

    def close(self, reason):
        if self.closed:
            return
        self.closed = True
        emit("closed", reason=reason)
        self.window.destroy()
        self.cleanup()
        self.app.quit()

    def cleanup(self):
        shutil.rmtree(self.filter_dir, ignore_errors=True)

    # ---- test only ------------------------------------------------------------------------------
    def read_probe(self):
        self.view.evaluate_javascript("JSON.stringify(window.__probe || null)", -1, None, None, None, self.on_probe)
        return False

    def on_probe(self, view, result):
        try:
            probe = json.loads(view.evaluate_javascript_finish(result).to_string())
        except Exception as e:  # noqa: BLE001 - reported, never fatal
            probe = {"error": str(e)[:300]}
        emit("selftest", probe=probe, uri=view.get_uri(), refused_navigations=self.refused, sandbox=sandbox_report(),
             verified_before_content=self.verified)
        self.close("selftest-complete")


def sandbox_report():
    """This viewer's WebKitWebProcess and whether its namespaces differ from ours (bubblewrap evidence)."""
    me = os.getpid()
    out = {"web_processes": []}
    for pid in filter(str.isdigit, os.listdir("/proc")):
        try:
            with open(f"/proc/{pid}/comm") as f:
                if not f.read().strip().startswith("WebKitWebProces"):
                    continue
            chain, p = [], int(pid)
            while p > 1 and len(chain) < 8:
                with open(f"/proc/{p}/stat") as f:
                    p = int(f.read().rsplit(")", 1)[1].split()[1])
                with open(f"/proc/{p}/comm") as f:
                    chain.append(f.read().strip())
                if p == me:
                    break
            if p != me:
                continue
            entry = {"pid": int(pid), "parents": chain}
            for ns in ("mnt", "net", "pid", "user", "ipc"):
                try:
                    entry[f"separate_{ns}_ns"] = os.readlink(f"/proc/{pid}/ns/{ns}") != os.readlink(f"/proc/self/ns/{ns}")
                except OSError:
                    entry[f"separate_{ns}_ns"] = None  # unreadable: not verified
            with open(f"/proc/{pid}/status") as f:
                entry["seccomp"] = next((line.split()[1] for line in f if line.startswith("Seccomp:")), None)
            entry["app_channel_inherited"] = holds_app_channel(pid)
            out["web_processes"].append(entry)
        except (OSError, ValueError, IndexError):
            continue
    return out


def channel_targets():
    """The /proc link targets ("pipe:[inode]") of the app's pipes."""
    targets = set()
    for fd in (CHANNEL["in"], CHANNEL["out"].fileno() if CHANNEL["out"] else None):
        if fd is not None:
            try:
                targets.add(os.readlink(f"/proc/self/fd/{fd}"))
            except OSError:
                pass
    return targets


def holds_app_channel(pid):
    """True if the process holds a descriptor to the app's pipes; None if its descriptors cannot be read."""
    targets = channel_targets()
    if not targets:
        return None
    try:
        fds = os.listdir(f"/proc/{pid}/fd")
    except OSError:
        return None
    for fd in fds:
        try:
            if os.readlink(f"/proc/{pid}/fd/{fd}") in targets:
                return True
        except OSError:
            continue
    return False


def verify_sandbox():
    """(problem, report): problem is None only when every web process of this viewer is verifiably sandboxed."""
    report = sandbox_report()
    processes = report["web_processes"]
    if not processes:
        return "no web process found", report
    for p in processes:
        for ns in REQUIRED_NAMESPACES:
            if p.get(f"separate_{ns}_ns") is not True:
                return f"web process shares or hides its {ns} namespace", report
        if p.get("seccomp") != REQUIRED_SECCOMP:
            return "web process has no seccomp filter", report
        if p.get("app_channel_inherited") is not False:
            return "web process can reach the app's pipes", report
    return None, report


def main(argv):
    if "--check" in argv:
        return check()
    selftest_ms = None
    if "--selftest" in argv:
        selftest_ms = max(0, min(60000, int(argv[argv.index("--selftest") + 1])))
    private_channel()
    unsafe = unsafe_environment()
    if unsafe:
        fail("refusing to start with unsafe environment variables: " + ",".join(unsafe)[:300])
    spec = read_spec()
    if shutil.which("bwrap") is None:
        fail("bubblewrap (bwrap) is not installed; the web content sandbox cannot start")
    sandbox = sandbox_can_start()
    if sandbox is not True:
        fail(f"the web content sandbox cannot start on this system: {sandbox}"[:300])
    try:
        modules = load_gi()
    except (ImportError, ValueError) as e:
        fail(f"WebKitGTK 6.0 is not available: {e}"[:300])
    Gio, GLib, Gtk, _ = modules
    GLib.set_prgname(APP_ID)  # X11 WM_CLASS; the Wayland app_id comes from the application id
    app = Gtk.Application(application_id=APP_ID, flags=Gio.ApplicationFlags.NON_UNIQUE)
    state = {}
    parent = os.getppid()

    def on_activate(application):
        try:
            host = state["host"] = Host(application, spec, modules, selftest_ms)
        except Refused as e:
            emit("error", message=str(e)[:300])
            state["code"] = 2
            application.quit()
            return

        def on_stdin(channel, condition):
            # Read a pending command first: the app writes "close" and then closes the pipe, so both can arrive together.
            line = channel.readline() if condition & GLib.IOCondition.IN else ""
            if line:
                try:
                    if json.loads(line).get("cmd") == "close":
                        host.close("app-request")
                        return False
                except (ValueError, AttributeError):
                    pass
                return True
            host.close("stdin-closed")
            return False

        def parent_alive():
            # If the app died without its stdin pipe closing (for example a descendant kept it open), stop anyway.
            if os.getppid() != parent:
                host.close("parent-gone")
                return False
            return True

        for pending in LEFTOVER:
            try:
                if json.loads(pending).get("cmd") == "close":
                    host.close("app-request")
                    return
            except (ValueError, AttributeError):
                continue
        channel = GLib.IOChannel.unix_new(CHANNEL["in"])
        GLib.io_add_watch(channel, GLib.PRIORITY_DEFAULT, GLib.IOCondition.IN | GLib.IOCondition.HUP | GLib.IOCondition.ERR, on_stdin)
        GLib.timeout_add(1000, parent_alive)

    app.connect("activate", on_activate)
    app.run([sys.argv[0]])
    return state.get("code", 0)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
