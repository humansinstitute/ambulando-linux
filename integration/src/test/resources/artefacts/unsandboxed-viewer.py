#!/usr/bin/env python3
"""TEST ONLY. Never shipped and never used by the app.

Runs the real viewer with its environment guard switched off and WebKit's own
sandbox disabled (WEBKIT_DISABLE_SANDBOX_THIS_IS_DANGEROUS=1 is set by the test).
The viewer's runtime check must then find an unsandboxed web process on its blank
page and refuse before any artefact content is loaded.

Usage: WEBKIT_DISABLE_SANDBOX_THIS_IS_DANGEROUS=1 python3 -I unsandboxed-viewer.py HELPER
(the spec line arrives on stdin, as from the app)
"""
import importlib.util
import sys

spec = importlib.util.spec_from_file_location("artefact_host_under_test", sys.argv[1])
host = importlib.util.module_from_spec(spec)
spec.loader.exec_module(host)
host.UNSAFE_ENV_PREFIXES = ("AMBULANDO_TEST_NEVER_SET_",)  # let the dangerous variable through to WebKit
host.sandbox_can_start = lambda: True  # skip the up-front bubblewrap probe so the run-time check is what refuses
sys.exit(host.main([]))
