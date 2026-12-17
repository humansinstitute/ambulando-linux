#!/usr/bin/env python3
"""TEST ONLY. Never shipped and never used by the app.

Loads the synthetic probe page in a bare WebKitGTK 6.0 view with no CSP, no
content filter and no navigation policy, for a few seconds. The live viewer
test runs it as a control: the loopback sentinel must log requests from this
run, which proves the probe would detect a leak from the real viewer.

Usage: python3 -I unprotected-control.py PROBE_HTML SECONDS
"""
import sys

import gi

gi.require_version("Gtk", "4.0")
gi.require_version("WebKit", "6.0")
from gi.repository import GLib, Gtk, WebKit  # noqa: E402

html_path, seconds = sys.argv[1], int(sys.argv[2])
with open(html_path, encoding="utf-8") as f:
    html = f.read()

app = Gtk.Application(application_id="studio.otherstuff.ambulando.UnprotectedControl")


def on_activate(application):
    window = Gtk.ApplicationWindow(application=application, title="Unprotected control (test only)")
    session = WebKit.NetworkSession.new_ephemeral()
    view = WebKit.WebView(network_session=session)
    window.set_child(view)
    window.set_default_size(800, 600)
    window.present()
    view.load_html(html, "http://127.0.0.1/")
    GLib.timeout_add_seconds(seconds, application.quit)


app.connect("activate", on_activate)
sys.exit(app.run([sys.argv[0]]))
