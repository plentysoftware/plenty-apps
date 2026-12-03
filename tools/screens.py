#!/usr/bin/env python3
"""
The screen check every Plenty app runs on an Android emulator (see each app's "Screens" workflow).

It goes through first open, every main tab, and every settings page and button, the way a person would:
taps it, takes a screenshot, and notes what happened (opened a page, opened a dialog, changed something,
did nothing, or crashed). Then it does the same in dark mode, and finishes with the app icon on a round and a
square launcher. Everything goes in <out>/report.md and <out>/shots/.

Usage: screens.py <apk> <out dir>

With PLENTY_HOUSEHOLD set to a plentyconnect://join link (tools/household.mjs makes one), the app first joins that
test household, waits for it to sync, and then goes through everything once, joined: the "Household" check.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

APK, OUT = sys.argv[1], sys.argv[2]
HOUSEHOLD = os.environ.get("PLENTY_HOUSEHOLD", "").strip()
SHOTS = os.path.join(OUT, "shots")
os.makedirs(SHOTS, exist_ok=True)
report = []
problems = []

# Never tapped: they would wipe the test phone, leave, or send something somewhere.
SKIP = re.compile(r"delete|clear|erase|reset all|remove|forget|leave|sign out|empty|send feedback|report a problem|"
                  r"\bcall\b|call back|text |github|website|source code|privacy policy|licen[cs]e|donate|\brate\b", re.I)


def sh(*args, timeout=60):
    try:
        return subprocess.run(args, capture_output=True, text=True, timeout=timeout).stdout
    except subprocess.TimeoutExpired:
        return ""


def adb(*args, timeout=60):
    return sh("adb", *args, timeout=timeout)


def shell(cmd, timeout=60):
    return adb("shell", cmd, timeout=timeout)


def package_of(apk):
    tools = os.path.join(os.environ.get("ANDROID_HOME", "/usr/local/lib/android/sdk"), "build-tools")
    for v in sorted(os.listdir(tools), reverse=True):
        aapt = os.path.join(tools, v, "aapt2")
        if os.path.exists(aapt):
            out = sh(aapt, "dump", "packagename", apk)
            if out.strip():
                return out.strip()
    raise SystemExit("can't read the package name")


PKG = package_of(APK)
counter = [0]


def shot(name):
    counter[0] += 1
    safe = re.sub(r"[^a-zA-Z0-9]+", "-", name).strip("-").lower()[:60]
    path = os.path.join(SHOTS, f"{counter[0]:03d}-{safe}.png")
    with open(path, "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout)
    report.append(f"![{name}](shots/{os.path.basename(path)})  \n{name}\n")
    return path


def dump():
    root = _dump()
    # the emulator's own launcher sometimes stops answering: say Wait and carry on
    for _ in range(3):
        texts = [n.get("text") or "" for n in nodes(root)]
        if not any("isn't responding" in t or "isn’t responding" in t for t in texts):
            break
        w = next((n for n in nodes(root) if (n.get("text") or "") == "Wait"), None)
        if w is None:
            break
        tap(w)
        time.sleep(1.5)
        root = _dump()
    return root


def _dump():
    for _ in range(3):
        out = shell("uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml", timeout=40)
        if "<hierarchy" in out:
            try:
                return ET.fromstring(out[out.index("<hierarchy"):])
            except ET.ParseError:
                pass
        time.sleep(1)
    return None


def nodes(root):
    return [] if root is None else list(root.iter("node"))


def bounds(n):
    m = re.findall(r"\d+", n.get("bounds", ""))
    return tuple(int(x) for x in m) if len(m) == 4 else None


def label(n):
    own = (n.get("text") or n.get("content-desc") or "").strip()
    if own:
        return own
    for c in n.iter("node"):
        t = (c.get("text") or c.get("content-desc") or "").strip()
        if t:
            return t
    return ""


def signature(root):
    return [((n.get("text") or n.get("content-desc") or "") + ("✓" if n.get("checked") == "true" else ""))
            for n in nodes(root) if n.get("package") == PKG and (n.get("text") or n.get("content-desc"))]


def top():
    # the resumed activity (mCurrentFocus can be empty or a popup window on newer Android)
    for cmd in ("dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity|ResumedActivity:' | head -1",
                "dumpsys window | grep -E 'mCurrentFocus|mFocusedApp' | head -2"):
        out = shell(cmd)
        m = re.search(r"([a-zA-Z0-9_.]+)/([a-zA-Z0-9_.$]+)", out)
        if m:
            return (m.group(1), m.group(2))
    return ("", "")


def tap(n):
    b = bounds(n)
    if b:
        shell(f"input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}")
        time.sleep(1.2)


def find(text, root=None):
    root = root if root is not None else dump()
    for n in nodes(root):
        if n.get("package") == PKG and label(n).lower() == text.lower() and n.get("clickable") == "true":
            return n
    for n in nodes(root):
        if n.get("package") == PKG and text.lower() in label(n).lower():
            return n
    return None


def crashed():
    out = adb("logcat", "-d", "-b", "crash")
    if PKG in out:
        adb("logcat", "-c", "-b", "crash")
        return out[-3000:]
    return None


def note(line):
    print(line)
    report.append(line + "\n")


def back():
    shell("input keyevent KEYCODE_BACK")
    time.sleep(0.8)


def launch():
    shell(f"monkey -p {PKG} -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1")
    time.sleep(3)


def open_settings():
    shell(f"am start -a android.intent.action.APPLICATION_PREFERENCES -p {PKG}")
    time.sleep(2)


def clickables(root):
    """The rows and buttons on screen, top to bottom, that belong to the app."""
    out = []
    for n in nodes(root):
        if n.get("package") != PKG or n.get("clickable") != "true":
            continue
        name = label(n)
        b = bounds(n)
        if not name or not b or b[3] - b[1] < 20:
            continue
        out.append((b[1], name, n))
    out.sort(key=lambda x: x[0])
    seen, result = set(), []
    for _, name, n in out:
        if name not in seen:
            seen.add(name)
            result.append((name, n))
    return result


def scroll_down():
    shell("input swipe 540 1700 540 700 400")
    time.sleep(0.8)


def explore(page_name, depth, path, done):
    """Taps every row on this page (scrolling down to reach them all), notes what each does, and goes one level
    into the pages it opens."""
    for _ in range(8):
        root = dump()
        if explore_visible(page_name, depth, path, done, root) == "lost":
            return
        before = signature(dump())
        scroll_down()
        if signature(dump()) == before:
            break


def explore_visible(page_name, depth, path, done, root):
    before = signature(root)
    before_top = top()
    for name, _ in clickables(root):
        if SKIP.search(name) or name.lower() in ("navigate up", "back", "search settings", "more options"):
            continue
        key = path + " > " + name
        if key in done:
            continue
        done.add(key)
        n = find(name)
        if n is None:
            continue
        tap(n)
        crash = crashed()
        after_top = top()
        root2 = dump()
        after = signature(root2)
        if crash:
            problems.append(f"CRASH after tapping **{key}**\n```\n{crash}\n```")
            note(f"- {key}: **crashed**")
            launch()
            open_settings()
            return "lost"
        if after_top[0] != PKG and after_top[0]:
            note(f"- {key}: opened another app ({after_top[0]})")
            back()
            if top()[0] != PKG:
                shell(f"am force-stop {after_top[0]}")
                open_settings()
                return "lost"
            continue
        if after_top != before_top or (after != before and len(set(after) ^ set(before)) > 3):
            shot(f"{key}")
            note(f"- {key}: opened a new screen or dialog")
            if depth > 0 and after_top != before_top:
                explore(name, depth - 1, key, done)
            back()
            if top() != before_top:
                back()
        elif after != before:
            note(f"- {key}: changed something on the page")
            shot(f"{key} (changed)")
            tap(find(name) or n)          # change it back
        else:
            problems.append(f"Nothing happened after tapping **{key}**")
            note(f"- {key}: **nothing happened**")


def first_open(mode):
    """Every step of the welcome, with the plain choice each time, then Android's own permission prompts."""
    # the app's first screen can take a few seconds on a cold emulator: wait for it before reading it
    for _ in range(8):
        if signature(dump()):
            break
        time.sleep(2)
    for i in range(8):
        root = dump()
        s = " ".join(signature(root)).lower()
        if "welcome" in s or "privacy" in s or "backup" in s or "household" in s or "look" in s or "by default" in s:
            shot(f"{mode}: first open {i + 1}")
            for choice in ("Let's start", "I agree, carry on", "Start fresh", "Not now", "Sticky note", "Got it", "Done", "OK"):
                n = find(choice, root)
                if n is not None:
                    tap(n)
                    break
            else:
                break
        else:
            break
    for _ in range(4):
        n = None
        for t in ("While using the app", "Allow", "Don't allow", "Cancel", "Not now"):
            root = dump()
            for c in nodes(root):
                if label(c) == t and c.get("clickable") == "true":
                    n = c
                    break
            if n is not None:
                break
        if n is None:
            break
        tap(n)


def open_items(where, count=2):
    """Opens the first few things in the list on this screen (a card, a note, an event…), takes a picture of each,
    and taps the buttons along its top (star, edit, ⋮), so the screens behind the list get checked too."""
    home = top()
    root = dump()
    home_sig = signature(root)
    rows = [(name, n) for name, n in clickables(root)
            if (b := bounds(n)) and 480 < b[1] and b[3] < 1750 and b[3] - b[1] > 150 and not SKIP.search(name)
            and not re.match(r"(new |add|search|filter|sort|all$|pinned$|shared$|archived$)", name, re.I)]
    for name, _ in rows[:count]:
        n = find(name)
        if n is None:
            continue
        before = signature(dump())
        tap(n)
        crash = crashed()
        if crash:
            problems.append(f"CRASH after opening **{where}: {name}**\n```\n{crash}\n```")
            note(f"- {where}: opening {name} **crashed**")
            launch()
            return
        if top() == home and signature(dump()) == before:
            continue
        shot(f"{where}: {name}")
        note(f"- {where}: opened {name}")
        inside = top()
        for bname, bn in clickables(dump()):
            b = bounds(bn)
            if not b or b[1] > 650 or SKIP.search(bname) or bname.lower() in ("navigate up", "back", "search"):
                continue
            n2 = find(bname)
            if n2 is None:
                continue
            was = signature(dump())
            tap(n2)
            crash = crashed()
            if crash:
                problems.append(f"CRASH after tapping **{where}: {name} > {bname}**\n```\n{crash}\n```")
                note(f"- {where}: {name} > {bname}: **crashed**")
                launch()
                return
            if top() != inside:
                shot(f"{where}: {name} > {bname}")
                back()
            elif signature(dump()) != was:
                shot(f"{where}: {name} > {bname} (changed)")
                # a star or a menu: tap again or Back to undo it
                if len(set(signature(dump())) ^ set(was)) <= 3:
                    n3 = find(bname)
                    if n3 is not None:
                        tap(n3)
                else:
                    back()
            if top() != inside:
                break
        # back to the list: another screen, or a dialog or sheet over the same screen, is closed with Back
        for _ in range(4):
            if top() == home and len(set(signature(dump())) ^ set(home_sig)) <= 3:
                break
            back()
        if top() != home:
            launch()
            return


def run(mode):
    note(f"\n## {mode}\n")
    launch()
    first_open(mode)
    if HOUSEHOLD:
        join_household(mode)
        first_open(f"{mode} (joined)")
    shot(f"{mode}: main screen")
    # what's in the list: open the first few things and the buttons over them
    open_items(f"{mode}: main screen")
    launch()
    # every tab in the bottom bar, and the top bar buttons
    root = dump()
    main_screen = top()
    for name, n in clickables(root):
        b = bounds(n)
        if b and b[1] > 1700 and not SKIP.search(name):
            tap(n)
            shot(f"{mode}: tab {name}")
            # a + button opens a sheet or editor over the tabs: close it before the next tab
            if re.match(r"(new |add)", name, re.I):
                back()
                back()
            elif top() == main_screen:
                open_items(f"{mode}: tab {name}", 1)
            # a button that opened another screen (a + button): back to the main screen for the next tab
            if top() != main_screen:
                back()
    crash = crashed()
    if crash:
        problems.append(f"CRASH on the main screens ({mode})\n```\n{crash}\n```")
        launch()
    # the buttons in the top bar too (⋮ More, filters, Today…): each opened, checked, closed again
    root = dump()
    for name, n in clickables(root):
        b = bounds(n)
        if not b or b[1] > 650 or SKIP.search(name) or name.lower() in ("search", "settings", "navigate up", "back"):
            continue
        before = signature(dump())
        before_top = top()
        n2 = find(name)
        if n2 is None:
            continue
        tap(n2)
        crash = crashed()
        if crash:
            problems.append(f"CRASH after tapping **{mode}: top bar {name}**\n```\n{crash}\n```")
            note(f"- top bar {name}: **crashed**")
            launch()
            continue
        if top() != before_top or signature(dump()) != before:
            shot(f"{mode}: top bar {name}")
            back()
            if top() != main_screen:
                launch()
    # settings, every page and button
    open_settings()
    shot(f"{mode}: settings")
    explore("Settings", 2 if HOUSEHOLD else 1 if mode == "light" else 0, "Settings", set())


def join_household(mode):
    """Joins the test household with its link (as scanning the server's QR code would), and lets it sync."""
    shell(f"am start -a android.intent.action.VIEW -d '{HOUSEHOLD}' -p {PKG}")
    time.sleep(4)
    shot(f"{mode}: joining the household")
    n = find("Join")
    if n is None:
        problems.append("The join screen had no Join button")
        return
    tap(n)
    # joined: a message saying so, then OK/Done to close it
    for _ in range(20):
        time.sleep(1.5)
        root = dump()
        s = " ".join(signature(root))
        if "Joined" in s or "joined" in s:
            shot(f"{mode}: joined")
            for choice in ("OK", "Done", "Got it", "Close"):
                b = find(choice, root)
                if b is not None:
                    tap(b)
                    break
            break
        if "Couldn" in s or "Can't" in s or "isn't" in s:
            shot(f"{mode}: join problem")
            problems.append(f"Joining the household failed: {s[:300]}")
            break
    crash = crashed()
    if crash:
        problems.append(f"CRASH while joining the household\n```\n{crash}\n```")
    # give it time to sync both ways, then open it afresh
    time.sleep(25)
    shell(f"am force-stop {PKG}")
    launch()
    time.sleep(10)
    note(f"- joined the test household ({mode})")


def icons():
    note("\n## The icon on the home screen\n")
    shell("input keyevent KEYCODE_HOME")
    time.sleep(1)
    shell("input swipe 540 1900 540 400 300")
    time.sleep(2)
    shot("app drawer")


def main():
    adb("install", "-r", "-g", APK, timeout=300)
    adb("logcat", "-c", "-b", "all")
    shell("settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0")
    shell("cmd uimode night no")
    run("light")
    if HOUSEHOLD:
        # joined: one go through is the point (a second, in dark mode, would need the household set up again)
        with open(os.path.join(OUT, "report.md"), "w") as f:
            f.write(f"# Household check: {PKG}\n\n")
            f.write("## Problems\n\n" + ("\n".join(f"- {p}" for p in problems) if problems else "None found.") + "\n")
            f.write("\n".join(report))
        print(f"{len(problems)} problems")
        return
    shell(f"pm clear {PKG}")
    adb("install", "-r", "-g", APK, timeout=300)
    shell("cmd uimode night yes")
    run("dark")
    shell("cmd uimode night no")
    icons()
    with open(os.path.join(OUT, "report.md"), "w") as f:
        f.write(f"# Screen check: {PKG}\n\n")
        f.write("## Problems\n\n" + ("\n".join(f"- {p}" for p in problems) if problems else "None found.") + "\n")
        f.write("\n".join(report))
    print(f"{len(problems)} problems")


main()
