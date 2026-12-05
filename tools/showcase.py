#!/usr/bin/env python3
"""Pictures of a Plenty app for its website page, its README and F-Droid: the app joined to a lived-in household
(tools/household.mjs with PLENTY_SHOWCASE=1), each main screen in light and dark, with a tidy status bar.

    PLENTY_HOUSEHOLD=<join link> PLENTY_CONNECT_APK=<connect.apk> python3 showcase.py <app.apk> <out dir>

Writes <out>/shots/NN-<light|dark>-<what>.png and <out>/shots.json (the order and a caption for each).
Uses the screen check's own helpers (tools/screens.py), so it moves through an app the same way.
"""
import json
import os
import re
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import screens as S  # noqa: E402  (reads the APK and out dir from argv)

shots = []


def demo_bar(on=True):
    """Android's demo mode: 9:41, full signal and battery, no notifications."""
    if not on:
        S.shell("am broadcast -a com.android.systemui.demo -e command exit")
        return
    S.shell("settings put global sysui_demo_allowed 1")
    for cmd in ("-e command enter",
                "-e command clock -e hhmm 0941",
                "-e command battery -e level 100 -e plugged false",
                "-e command network -e wifi show -e level 4 -e mobile show -e datatype none -e level 4",
                "-e command notifications -e visible false"):
        S.shell(f"am broadcast -a com.android.systemui.demo {cmd}")


def take(mode, what):
    time.sleep(1.2)
    S.dump()  # answers an "isn't responding" first
    name = f"{len(shots) + 1:02d}-{mode}-{re.sub(r'[^a-z0-9]+', '-', what.lower()).strip('-')[:40]}"
    path = os.path.join(S.SHOTS, name + ".png")
    with open(path, "wb") as f:
        f.write(S.subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout)
    shots.append({"file": os.path.basename(path), "mode": mode, "what": what})


def tabs(root):
    """The bottom bar's tabs (or a side rail on a wide screen), left to right."""
    out = []
    for name, n in S.clickables(root):
        b = S.bounds(n)
        if b and b[1] > S.y(0.85) and not S.SKIP.search(name) and not re.match(r"(new |add)", name, re.I):
            out.append((b[0], name))
    return [name for _, name in sorted(out)]


def steps(mode, var):
    """A few scripted steps for an app that needs them before (or after) its pictures, from an environment variable:
    tap:<text>, type:<text>, back, hidekeys, wait:<seconds>, shot:<caption>, separated by ;. For example Plenty Weather's
    "tap:Use my location;wait:10", or Plenty Mail's setup guide (it has no bottom bar to walk through)."""
    for step in filter(None, (x.strip() for x in os.environ.get(var, "").split(";"))):
        kind, _, arg = step.partition(":")
        if kind == "tap":
            n = None
            for _ in range(5):
                n = S.find(arg)
                if n is not None:
                    break
                time.sleep(1.5)
            if n is None:
                S.note(f"showcase step: no '{arg}' to tap")
                continue
            S.tap(n)
            time.sleep(1.5)
        elif kind == "type":
            S.shell("input text " + arg.replace(" ", "%s"))
            time.sleep(1)
        elif kind == "back":
            S.back()
        elif kind == "hidekeys":
            # Back only if the keyboard is up, so it doesn't leave the screen when it isn't
            if "mInputShown=true" in (S.shell("dumpsys input_method | grep mInputShown") or ""):
                S.back()
        elif kind == "wait":
            time.sleep(float(arg or 2))
        elif kind == "shot":
            take(mode, arg)


def pass_through(mode):
    S.launch()
    time.sleep(3)
    main = S.top()
    take(mode, "main screen")
    names = tabs(S.dump())
    for name in names[1:]:
        n = S.find(name, clickable_only=True)
        if n is None:
            continue
        S.tap(n)
        take(mode, name)
    if names:
        n = S.find(names[0], clickable_only=True)
        if n is not None:
            S.tap(n)
    # the first thing in the list, opened (an event, a note, a card, a recipe…)
    root = S.dump()
    for name, n in S.clickables(root):
        b = S.bounds(n)
        if b and S.y(0.22) < b[1] and b[3] < S.y(0.8) and b[3] - b[1] > 120 and not S.SKIP.search(name):
            S.tap(n)
            time.sleep(1.5)
            if S.top()[0] == S.PKG and S.top() != main:
                take(mode, "opened")
                S.back()
            break


def main():
    S.adb("install", "-r", "-g", S.APK, timeout=300)
    S.roles()
    S.shell("settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0")
    S.shell(f"appops set {S.PKG} MANAGE_EXTERNAL_STORAGE allow")
    S.shell("cmd uimode night no")
    S.screen_size()
    demo_bar()
    if S.CONNECT_APK and S.HOUSEHOLD and S.CONNECT_PKG != S.PKG:
        S.join_connect_app()
    S.launch()
    S.first_open("showcase")
    # what came back from the server: a moment to settle
    time.sleep(8)
    steps("light", "PLENTY_SHOWCASE_BEFORE")
    pass_through("light")
    S.shell("cmd uimode night yes")
    S.shell(f"am force-stop {S.PKG}")
    time.sleep(1)
    pass_through("dark")
    S.shell("cmd uimode night no")
    steps("light", "PLENTY_SHOWCASE_AFTER")
    demo_bar(False)
    with open(os.path.join(S.OUT, "shots.json"), "w") as f:
        json.dump({"package": S.PKG, "shots": shots, "problems": S.problems}, f, indent=1)
    print(f"{len(shots)} pictures", S.problems)


if __name__ == "__main__":
    main()
