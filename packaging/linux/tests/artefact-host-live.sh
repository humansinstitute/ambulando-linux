#!/usr/bin/env bash
# Live checks of the HTML artefact viewer on a Linux machine with a display:
# isolation (a loopback sentinel logs any request that escapes), an
# unprotected control run that proves the sentinel would see a leak, closing
# from the app, killing the app process, and (optionally) real X11 input.
#
# Synthetic content only. Run it on a disposable machine or a test account on
# a real target; it opens and closes viewer windows on the current display.
#
# Usage: packaging/linux/tests/artefact-host-live.sh [--input] [--helper PATH]
#   --input        also click and type into the artefact with xdotool (X11 only)
#   --helper PATH  test an installed helper instead of the tracked one
# Needs: the viewer packages (see packaging/linux/README.md), JDK 21, and for
# --input xdotool on an X11 display (Xvfb works).

set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
input=""
helper=""
while [ $# -gt 0 ]; do
  case "$1" in
    --input) input="xdotool"; shift ;;
    --helper) helper="$(cd "$(dirname "$2")" && pwd)/$(basename "$2")"; shift 2 ;;
    *) echo "unknown argument: $1" >&2; exit 2 ;;
  esac
done

[ "$(uname -s)" = "Linux" ] || { echo "Linux only" >&2; exit 2; }
[ -n "${WAYLAND_DISPLAY:-}${DISPLAY:-}" ] || { echo "needs a display (WAYLAND_DISPLAY or DISPLAY)" >&2; exit 2; }

work="$(mktemp -d "${TMPDIR:-/tmp}/ambulando-viewer-live.XXXXXX")"
sentinel_pid=""
cleanup() {
  [ -n "$sentinel_pid" ] && kill "$sentinel_pid" 2>/dev/null || true
  rm -rf "$work"
}
trap cleanup EXIT

# Loopback sentinel: logs every request that reaches it, answers 200 to all.
cat >"$work/sentinel.py" <<'EOF'
import http.server, socketserver, sys, time
log = sys.argv[1]
class H(http.server.BaseHTTPRequestHandler):
    def _hit(self):
        with open(log, "a") as f:
            f.write(f"{time.time():.3f} {self.command} {self.path}\n")
        self.send_response(200); self.send_header("Access-Control-Allow-Origin", "*"); self.end_headers(); self.wfile.write(b"sentinel")
    do_GET = do_POST = do_HEAD = do_OPTIONS = _hit
    def log_message(self, *a): pass
class S(socketserver.ThreadingMixIn, http.server.HTTPServer): daemon_threads = True
s = S(("127.0.0.1", 0), H)
print(s.server_address[1], flush=True)
s.serve_forever()
EOF
: >"$work/sentinel.log"
python3 -I "$work/sentinel.py" "$work/sentinel.log" >"$work/port" &
sentinel_pid=$!
for _ in $(seq 1 50); do [ -s "$work/port" ] && break; sleep 0.1; done
port="$(head -1 "$work/port")"
[ -n "$port" ] || { echo "sentinel did not start" >&2; exit 1; }

export AMBULANDO_LIVE_VIEWER=1
export AMBULANDO_LIVE_SENTINEL="http://127.0.0.1:$port"
export AMBULANDO_LIVE_SENTINEL_LOG="$work/sentinel.log"
[ -n "$input" ] && export AMBULANDO_LIVE_INPUT="$input"
[ -n "$helper" ] && export AMBULANDO_LIVE_HELPER="$helper"

cd "$repo_root"
status=0
./gradlew --no-daemon --console=plain :integration:test --rerun \
  --tests 'studio.otherstuff.ambulando.linux.integration.artefacts.WebKitArtefactHostLiveTest' -i 2>&1 \
  | grep -E 'live-|WebKitArtefactHostLiveTest >|FAILED|PASSED|SKIPPED|BUILD' || status=$?
report="integration/build/test-results/test/TEST-studio.otherstuff.ambulando.linux.integration.artefacts.WebKitArtefactHostLiveTest.xml"
[ -f "$report" ] && grep -o '<testsuite [^>]*' "$report" | sed 's/ timestamp.*//'
echo "sentinel requests logged (all from the unprotected control): $(wc -l <"$work/sentinel.log")"
grep -q 'failures="0" errors="0"' "$report" || status=1
exit $status
