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

With PLENTY_CONNECT_APK set too (the Plenty Connect app, signed with the same key as the app), the Plenty Connect
app is installed and joined first, the way most people set up, and the app joins through "Use Plenty Connect?" in
its first-time setup. Then come the scenarios, each checked on the server itself (tools/household_check.mjs, with
PLENTY_HOUSEHOLD_DIR the household's out folder), not only on screen:
  - a fresh install after Plenty Connect is joined, with Declan's old phone's things coming back
  - uninstalling and installing again: the old install is replaced, and nothing is lost or doubled
  - leaving Plenty Connect and joining again: the same device, nothing lost or doubled
  - Declan's second phone: its things stay its own
"""
import json
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

APK, OUT = sys.argv[1], sys.argv[2]
HOUSEHOLD = os.environ.get("PLENTY_HOUSEHOLD", "").strip()
CONNECT_APK = os.environ.get("PLENTY_CONNECT_APK", "").strip()
HOUSEHOLD_DIR = os.environ.get("PLENTY_HOUSEHOLD_DIR", "").strip()
HERE = os.path.dirname(os.path.abspath(__file__))
# which screen to check on (PLENTY_SCREEN_VARIANT): normal, large-text, small-phone, tablet, sideways, dim-dark
# (dark without true black; the plain dark pass is true black, the default). Set up in main().
# PLENTY_FONT_SCALE: the text size for large-text (1.5). PLENTY_SCREEN_PIN=1: set a screen lock PIN (1111).
# Without PLENTY_SCREEN_VARIANT (an app's own older workflow that set the screen up itself with adb before running
# this), the screen is left as it was set and the variant is worked out from it (see set_variant).
VARIANT_GIVEN = bool(os.environ.get("PLENTY_SCREEN_VARIANT", "").strip())
VARIANT = os.environ.get("PLENTY_SCREEN_VARIANT", "normal").strip() or "normal"
FONT_SCALE = os.environ.get("PLENTY_FONT_SCALE", "1.5").strip() or "1.5"
W, H = 1080, 2400
SHOTS = os.path.join(OUT, "shots")
os.makedirs(SHOTS, exist_ok=True)
report = []
problems = []

# Never tapped: they would wipe the test phone, leave, or send something somewhere.
SKIP = re.compile(r"delete|clear|erase|reset all|remove|forget|leave|disconnect|sign out|empty|send feedback|report a problem|"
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
CONNECT_PKG = package_of(CONNECT_APK) if CONNECT_APK else None
if CONNECT_PKG == PKG:
    # checking the Plenty Connect app itself: it's the one that joins
    CONNECT_APK, CONNECT_PKG = "", None
# the app's key on the server (Connect.appKey): its id after "org.plentysoftware.", without ".debug"
APP_KEY = re.sub(r"\.debug$", "", PKG).split(".")[-1]
counter = [0]


def shot(name):
    # a launcher "isn't responding" over the screen: answered first (dump says Wait)
    dump()
    counter[0] += 1
    safe = re.sub(r"[^a-zA-Z0-9]+", "-", name).strip("-").lower()[:60]
    path = os.path.join(SHOTS, f"{counter[0]:03d}-{safe}.png")
    # right after the screen size changes (small phone, tablet) screencap can hand back nothing: try again
    data = b""
    for attempt in range(4):
        try:
            data = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout
        except subprocess.TimeoutExpired:
            data = b""
        if data.startswith(b"\x89PNG") and len(data) > 1000:
            break
        time.sleep(1.5 * (attempt + 1))
    if not data.startswith(b"\x89PNG"):
        # last try: on the phone, then pulled (exec-out sometimes loses the bytes)
        shell("screencap -p /sdcard/plenty-shot.png", timeout=60)
        adb("pull", "/sdcard/plenty-shot.png", path, timeout=60)
        if os.path.exists(path) and os.path.getsize(path) > 0:
            report.append(f"![{name}](shots/{os.path.basename(path)})  \n{name}\n")
            return path
        problems.append(f"The screenshot for **{name}** came out empty")
    with open(path, "wb") as f:
        f.write(data)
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


def screen_size():
    """The screen as it is now (wm size's override, turned for sideways), so swipes and areas fit any screen."""
    global W, H
    out = shell("wm size")
    m = re.search(r"Override size: (\d+)x(\d+)", out) or re.search(r"Physical size: (\d+)x(\d+)", out)
    if m:
        W, H = int(m.group(1)), int(m.group(2))
    rot = shell("dumpsys input | grep -m1 -E 'SurfaceOrientation|orientation='")
    r = re.search(r"(?:SurfaceOrientation|orientation)=?:? *(\d)", rot)
    if r and r.group(1) in ("1", "3") and H > W:
        W, H = H, W
    return W, H


def y(frac):
    return int(H * frac)


def x(frac):
    return int(W * frac)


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


_TASKBAR = None


def taskbar_top():
    """Where Android's tablet taskbar starts (it sits over the app's bottom rows), or the screen's height if none."""
    global _TASKBAR
    if _TASKBAR is None:
        _TASKBAR = H
        out = shell("dumpsys window windows | grep -A12 -i 'Window{.*Taskbar' | grep -m1 -E 'mFrame=|frame='")
        m = re.search(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", out)
        if m and int(m.group(2)) > H // 2:
            _TASKBAR = int(m.group(2))
    return _TASKBAR


def tap(n):
    b = bounds(n)
    if not b:
        return
    cy = (b[1] + b[3]) // 2
    if cy >= taskbar_top() - 8:
        # under the tablet taskbar: a tap there opens the taskbar's app instead. Bring the row up first.
        name = label(n)
        shell(f"input swipe {x(0.5)} {y(0.7)} {x(0.5)} {y(0.45)} 400")
        time.sleep(0.8)
        again = find(name) if name else None
        b2 = bounds(again) if again is not None else None
        if b2:
            b = b2
    shell(f"input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}")
    time.sleep(1.2)


def find(text, root=None, clickable_only=False):
    """The tappable thing called [text]: a clickable node with that name, else a clickable row that holds it (a
    section heading with the same words isn't tappable, so it's passed over), else, unless [clickable_only], any
    node with the words in it."""
    root = root if root is not None else dump()
    t = text.lower()
    mine = [n for n in nodes(root) if n.get("package") == PKG]
    for n in mine:
        if n.get("clickable") == "true" and label(n).lower() == t:
            return n
    for n in mine:
        if n.get("clickable") == "true" and any(((c.get("text") or c.get("content-desc") or "").strip().lower() == t) for c in n.iter("node")):
            return n
    for n in mine:
        if n.get("clickable") == "true" and t in label(n).lower():
            return n
    if clickable_only:
        return None
    for n in mine:
        if t in label(n).lower():
            return n
    return None


def find_scrolling(text, tries=10):
    """[find], from the top of the page and scrolling down until it turns up (rows below the fold on long settings
    pages; a page opened part way down still finds rows above where it opened)."""
    scroll_to_top()
    for _ in range(tries):
        root = dump()
        n = find(text, root, clickable_only=True)
        if n is not None:
            return n
        before = signature(root)
        scroll_down(root)
        if signature(dump()) == before:
            break
    return None


def crashed():
    """This app's crash since the last look, or None. Only crashes of the app's own process count: another
    process's crash that merely mentions the app (uiautomator's own, say) isn't the app's."""
    out = adb("logcat", "-d", "-b", "crash")
    if PKG not in out:
        return None
    mine = []
    for block in re.split(r"(?=FATAL EXCEPTION|\*\*\* \*\*\* \*\*\*)", out):
        proc = re.search(r"Process: ([\w.:]+)", block) or re.search(r">>> ([\w.:]+) <<<", block)
        if proc and proc.group(1).split(":")[0] == PKG:
            mine.append(block)
    adb("logcat", "-c", "-b", "crash")
    return "".join(mine)[-3000:] if mine else None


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
        # a field to type in (a search box, a name) is never tapped as a button: what it holds isn't a button's name
        if is_field(n):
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


def is_field(n):
    """A box you type in (search, a name, an address)."""
    cls = n.get("class") or ""
    return "EditText" in cls or "AutoCompleteTextView" in cls or n.get("password") == "true"


def keyboard_shown():
    return "mInputShown=true" in shell("dumpsys input_method | grep -m3 -E 'mInputShown'")


def dialog_showing(root=None):
    """A dialog or picker over the page: Android's dialog buttons or title, or a Cancel button of the app's."""
    root = root if root is not None else dump()
    for n in nodes(root):
        rid = n.get("resource-id") or ""
        if rid in ("android:id/button1", "android:id/button2", "android:id/button3", "android:id/alertTitle", "android:id/parentPanel") \
                or rid.endswith(":id/alertTitle") or rid.endswith(":id/buttonPanel"):
            return True
    return False


def close_overlays(before_top, tries=4):
    """Back until the keyboard and any dialog are gone (Back closes the keyboard first, then the dialog), staying on
    [before_top]'s screen."""
    for _ in range(tries):
        if top() != before_top:
            return
        if not keyboard_shown() and not dialog_showing():
            return
        back()


def norm(t):
    """A text with its numbers left out (a clock, a light meter, a progress count)."""
    return re.sub(r"\d+([.,:]\d+)*", "#", t)


def live_texts(root):
    """Texts on this screen that change by themselves (a light meter, a timer, "Syncing… 3 of 10"): looked at twice,
    a second apart. Changes in these don't count as a tap doing something."""
    first = set(signature(root))
    time.sleep(1.2)
    second = set(signature(dump()))
    return {norm(t) for t in first ^ second}


def steady(sig, live):
    return [t for t in sig if norm(t) not in live]


def browser_opened():
    """Whether the app just asked Android to open a web page (a link row): the browser may already have been open, or
    be slow to come to the front, so Android's own log says so."""
    out = adb("logcat", "-d", "-b", "main", "-b", "system", "-s", "ActivityTaskManager:I", timeout=30)
    return bool(re.search(r"START u\d+ \{[^}]*act=android\.intent\.action\.VIEW[^}]*dat=https?:", out))


def scroll_area(root=None):
    """The app's scrolling list on screen (the biggest scrollable node of the app), as bounds, or None."""
    root = root if root is not None else dump()
    best, area = None, 0
    for n in nodes(root):
        if n.get("package") != PKG or n.get("scrollable") != "true":
            continue
        b = bounds(n)
        if not b:
            continue
        a = (b[2] - b[0]) * (b[3] - b[1])
        if a > area:
            best, area = b, a
    return best


def swipe_in_list(down, root=None):
    """One swipe inside the list's own bounds (so it never starts on the top or bottom bar), about half the list's
    height, slow enough not to fling: rows aren't skipped on short or sideways screens."""
    b = scroll_area(root)
    if b and b[3] - b[1] > 200:
        cx = (b[0] + b[2]) // 2
        lo, hi = b[1] + int(0.25 * (b[3] - b[1])), b[1] + int(0.78 * (b[3] - b[1]))
    else:
        # no list found (a screen without the semantics): the old fractions of the screen
        cx, lo, hi = x(0.5), y(0.3), y(0.72)
    start, end = (hi, lo) if down else (lo, hi)
    shell(f"input swipe {cx} {start} {cx} {end} 1200")
    time.sleep(0.8)


def scroll_down(root=None):
    swipe_in_list(True, root)


def scroll_up(root=None):
    swipe_in_list(False, root)


def scroll_to_top(tries=8):
    """Up until the page stops moving."""
    for _ in range(tries):
        root = dump()
        before = signature(root)
        scroll_up(root)
        if signature(dump()) == before:
            break


def explore(page_name, depth, path, done):
    """Taps every row on this page (scrolling down to reach them all), notes what each does, and goes one level
    into the pages it opens."""
    for _ in range(8):
        root = dump()
        if explore_visible(page_name, depth, path, done, root) == "lost":
            return
        root = dump()
        before = signature(root)
        scroll_down(root)
        if signature(dump()) == before:
            break


def same_page(before, after):
    """Whether [after] is still the page [before] was, drawn again (Sync now, a Make it yours switch, a live value):
    most of what was on it is still there. A new page or a dialog keeps little of it."""
    b, a = set(before), set(after)
    if not b:
        return not a
    return len(b & a) / len(b) >= 0.6 and len(a - b) <= max(6, len(b) // 2)


def explore_visible(page_name, depth, path, done, root):
    before_top = top()
    live = live_texts(root)
    before = steady(signature(dump()), live)
    for name, _ in clickables(root):
        if SKIP.search(name) or name.lower() in ("navigate up", "back", "search settings", "more options"):
            continue
        # the tab already showing, or the title of the folder/page we are in, is not a button to try
        if name.strip().lower() == (page_name or "").strip().lower():
            continue
        if any(n0.get("selected") == "true" for n0 in [nd for nm, nd in clickables(root) if nm == name]):
            continue
        key = path + " > " + name
        if key in done:
            continue
        done.add(key)
        n = find(name)
        if n is None or is_field(n):
            continue
        # Android's log from here on, to see whether the tap asked for a web page
        adb("logcat", "-c", "-b", "main", "-b", "system")
        tap(n)
        crash = crashed()
        after_top = top()
        if keyboard_shown() and not dialog_showing():
            # a tap that only put the keyboard up (a field inside a row): nothing is typed, the keyboard goes away
            back()
        root2 = dump()
        after = steady(signature(root2), live)
        if crash:
            problems.append(f"CRASH after tapping **{key}**\n```\n{crash}\n```")
            note(f"- {key}: **crashed**")
            launch()
            open_settings()
            return "lost"
        if after_top[0] != PKG and after_top[0]:
            note(f"- {key}: opened another app ({after_top[0]})")
            # (a browser that was open already comes to the front: that's opened too)
            back()
            if top()[0] != PKG:
                shell(f"am force-stop {after_top[0]}")
                open_settings()
                return "lost"
            continue
        dialog = dialog_showing(root2)
        if after_top != before_top or dialog or (after != before and not same_page(before, after)):
            shot(f"{key}")
            note(f"- {key}: opened a {'dialog' if dialog else 'new screen'}")
            if depth > 0 and not dialog:
                explore(name, depth - 1, key, done)
            # back to this page: Back closes the keyboard, then a dialog (a long picker too), then the page it opened
            back()
            close_overlays(before_top)
            if top() != before_top:
                back()
            elif not same_page(before, steady(signature(dump()), live)):
                back()
                close_overlays(before_top)
        elif after != before:
            # the same page drawn again with something changed: a switch, Sync now, "Version copied"
            note(f"- {key}: changed something on the page")
            shot(f"{key} (changed)")
            if not re.search(r"sync now|version|copy", name, re.I):
                again = find(name)
                tap(again if again is not None else n)          # change it back
        elif browser_opened():
            # a link row: the browser may have been open already and not come to the front
            note(f"- {key}: opened a web page in the browser")
            if top()[0] != PKG:
                back()
        elif re.search(r"sync now", name, re.I):
            # Sync now can finish before the screen is read: the row reads "Synced" and nothing else moves
            note(f"- {key}: synced (the row may already read Synced)")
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
        if "welcome" in s or "privacy" in s or "backup" in s or "household" in s or "look" in s or "by default" in s or "plenty connect" in s:
            shot(f"{mode}: first open {i + 1}")
            choices = ("Let's start", "I agree, carry on", "Start fresh", "Not now", "Sticky note", "Got it", "Done", "OK")
            if CONNECT_APK:
                # the Plenty Connect app is joined: setup's first question is "Use Plenty Connect?", and the answer is yes
                choices = ("Yes, use Plenty Connect",) + choices
            for choice in choices:
                n = find(choice, root)
                if n is not None:
                    tap(n)
                    if choice.startswith("Yes, use"):
                        wait_for_sync(mode)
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
            if (b := bounds(n)) and y(0.2) < b[1] and b[3] < y(0.73) and b[3] - b[1] > 150 and not SKIP.search(name)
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
            if not b or b[1] > y(0.27) or SKIP.search(bname) or bname.lower() in ("navigate up", "back", "search"):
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


SEED = os.environ.get("PLENTY_SCREEN_SEED", "").strip()


def seed():
    """The app's own test data (PLENTY_SCREEN_SEED: a script in the app's repo, run with adb on hand and PLENTY_PKG
    set), so lists, grids and detail screens are drawn with something in them. Run after first open, each pass."""
    if not SEED or not os.path.exists(SEED):
        return
    env = dict(os.environ, PLENTY_PKG=PKG)
    try:
        r = subprocess.run(["bash", SEED], env=env, capture_output=True, text=True, timeout=300)
        note(f"- test data from {SEED}: {'added' if r.returncode == 0 else 'FAILED'}")
        if r.returncode != 0:
            problems.append(f"The app's test data script ({SEED}) failed:\n```\n{(r.stdout + r.stderr)[-1500:]}\n```")
    except Exception as e:
        problems.append(f"The app's test data script ({SEED}) didn't run: {e}")
    launch()


def run(mode):
    note(f"\n## {mode}\n")
    launch()
    first_open(mode)
    seed()
    if HOUSEHOLD and not CONNECT_APK:
        join_household(mode)
        first_open(f"{mode} (joined)")
    shot(f"{mode}: main screen")
    # what's in the list: open the first few things and the buttons over them
    open_items(f"{mode}: main screen")
    launch()
    # every tab in the bottom bar, and the top bar buttons
    root = dump()
    main_screen = top()
    main_sig = signature(root)
    for name, n in clickables(root):
        b = bounds(n)
        # the bottom bar, or on a wide screen (a tablet, sideways) a rail down the left side
        in_bar = b and (b[1] > y(0.85) or (W > H and b[2] < x(0.12) and b[1] > y(0.15)))
        if in_bar and not SKIP.search(name):
            found = find(name, clickable_only=True)
            n = found if found is not None else n
            tap(n)
            shot(f"{mode}: tab {name}")
            # a + button opens a sheet or editor over the tabs: close it (Back once, again only if it's still open)
            if re.match(r"(new |add)", name, re.I):
                back()
                if top() != main_screen:
                    back()
                if top()[0] != PKG:
                    launch()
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
        if not b or b[1] > y(0.27) or SKIP.search(name) or name.lower() in ("search", "settings", "navigate up", "back"):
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


def wait_for_sync(mode):
    """After "Yes, use Plenty Connect": joining and the first sync, until setup closes (up to 2 minutes)."""
    for _ in range(40):
        time.sleep(3)
        s = " ".join(signature(dump()))
        if "Getting your things" not in s and "Connecting" not in s:
            break
    shot(f"{mode}: after Use Plenty Connect")
    crash = crashed()
    if crash:
        problems.append(f"CRASH while joining through Use Plenty Connect? ({mode})\n```\n{crash}\n```")


def state():
    """What the server holds for Declan for this app (see household_check.mjs), or None."""
    if not HOUSEHOLD_DIR:
        return None
    out = sh("node", "--disable-warning=ExperimentalWarning", os.path.join(HERE, "household_check.mjs"), HOUSEHOLD_DIR, "state", APP_KEY, timeout=60)
    try:
        return json.loads(out)
    except ValueError:
        note(f"- couldn't read the server: {out[:300]}")
        return None


def live(st):
    """This app's installs on the emulator that are still on the server, oldest first: the test household's own
    phones (Declan's old phone and his work phone, there on purpose) are left out."""
    seeded = set(st.get("seeded") or [])
    return sorted((d for d in st["devices"] if not d["removed"] and d["prefix"] not in seeded), key=lambda d: d["added"])


def counts(st, prefix):
    return sum(r["byPrefix"].get(prefix, 0) for r in st["records"].values())


def totals(st):
    return {c: r["total"] for c, r in st["records"].items()}


def describe(st):
    return json.dumps({"devices": [(d["name"], d["prefix"], "removed" if d["removed"] else "on", d["replacedBy"]) for d in st["devices"]],
                       "records": {c: r["byPrefix"] for c, r in st["records"].items()}})


def check_seeded(st):
    """Declan's old phone's things came back, and his work phone's stayed its own. Followed by the exact ids each
    seeded phone sent (household.json), so apps whose ids aren't "<device prefix>.<id>" (Voice Recorder, Files) are
    checked too instead of always looking taken over; by id prefix only for an older household without them."""
    ids = st.get("seededIds") or {}
    old, other = ids.get("old") or [], ids.get("other") or []
    per_device = st.get("perDevice", True)
    if old or other:
        if per_device:
            # taken over by the new install: moved to its own name, so nothing is left under the old phone's ids
            left = [r for r in old if r["exists"]]
            if left:
                problems.append(f"Fresh install: {len(left)} things from Declan's old phone didn't come back "
                                f"(still on the old phone's name: the app doesn't take them over with ConnectRestore yet)")
        else:
            # the same id on every phone: they must still be there, not deleted
            gone = [r for r in old if not r["exists"]]
            if gone:
                problems.append(f"Fresh install: {len(gone)} things from Declan's old phone are gone from the server "
                                f"({', '.join(r['c'] + '/' + r['id'] for r in gone[:5])})")
        # the work phone is still on the server: what it sent must still be there, under its own ids
        taken = [r for r in other if not r["exists"]]
        if taken:
            problems.append(f"Second phone: {len(taken)} of the work phone's things were taken over or deleted, but that phone is still on the server "
                            f"({', '.join(r['c'] + '/' + r['id'] for r in taken[:5])})")
        return
    if st["oldPhone"] and counts(st, st["oldPhone"]):
        problems.append(f"Fresh install: {counts(st, st['oldPhone'])} things from Declan's old phone didn't come back "
                        f"(still on the old phone's name: the app doesn't take them over with ConnectRestore yet)")
    if per_device and st["otherPhone"] and not counts(st, st["otherPhone"]):
        problems.append("Second phone: the work phone's things were taken over, but that phone is still on the server")


def join_connect_app():
    """The Plenty Connect app first, joined to the household, as most people set up."""
    note("\n## Plenty Connect app first\n")
    adb("install", "-r", "-g", CONNECT_APK, timeout=300)
    allow_screenshots(CONNECT_PKG)
    shell(f"monkey -p {CONNECT_PKG} -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1")
    time.sleep(4)
    # its own first-time setup: the plain choice each time
    for _ in range(6):
        root = dump()
        n = None
        for choice in ("Let's start", "I agree, carry on", "Start fresh", "Not now", "Got it", "OK"):
            n = next((c for c in nodes(root) if c.get("package") == CONNECT_PKG and label(c).lower() == choice.lower()), None)
            if n is not None:
                break
        if n is None:
            break
        tap(n)
    shell(f"am start -a android.intent.action.VIEW -d '{HOUSEHOLD}' -p {CONNECT_PKG}")
    time.sleep(4)
    root = dump()
    n = next((c for c in nodes(root) if c.get("package") == CONNECT_PKG and label(c) == "Join"), None)
    if n is None:
        shot("Plenty Connect app: no Join button")
        problems.append("The Plenty Connect app's join screen had no Join button")
        return
    tap(n)
    # joining makes this phone's keys and talks to the server: on a slow emulator that can take a while (up to 2 min)
    for _ in range(60):
        time.sleep(2)
        root = dump()
        s = " ".join((c.get("text") or "") for c in nodes(root) if c.get("package") == CONNECT_PKG)
        # the Kotlin app said "Joined"; the Rust app (0.35.0) says "You're on <household>" with Got it
        if "Joined" in s or "joined" in s or "You're on" in s or "Got it" in s:
            shot("Plenty Connect app: joined")
            b = next((c for c in nodes(root) if c.get("package") == CONNECT_PKG and label(c) in ("OK", "Done", "Close", "Got it")), None)
            if b is not None:
                tap(b)
            note("- the Plenty Connect app joined the test household")
            return
    shot("Plenty Connect app: didn't join")
    problems.append("The Plenty Connect app didn't join the test household")


def scenarios():
    """Reinstalling, leaving and joining again, and a second phone: checked on the server (see the top of this file)."""
    note("\n## Scenarios (checked on the server)\n")
    st = state()
    if st is None:
        problems.append("Scenarios: couldn't read the test server")
        return
    on = live(st)
    note(f"- first install, after the Plenty Connect app: {describe(st)}")
    if not on:
        problems.append("Fresh install after Plenty Connect was joined: the app didn't join through Use Plenty Connect?")
        return
    first = on[-1]
    check_seeded(st)
    before = totals(st)

    # uninstall and install again
    adb("uninstall", PKG, timeout=120)
    adb("install", "-r", "-g", APK, timeout=300)
    allow_screenshots(PKG)
    roles()
    adb("logcat", "-c", "-b", "crash")
    launch()
    first_open("reinstalled")
    time.sleep(20)
    st = state()
    note(f"- uninstalled and installed again: {describe(st)}")
    on = live(st)
    if not on or on[-1]["id"] == first["id"]:
        problems.append("Reinstall: the new install didn't get a device of its own (it would write over the old install's things)")
    else:
        old = next((d for d in st["devices"] if d["id"] == first["id"]), None)
        if not old or old["replacedBy"] != on[-1]["id"]:
            problems.append("Reinstall: the old install wasn't marked as replaced (it shows as \"your other phone\")")
        if counts(st, first["prefix"]):
            problems.append(f"Reinstall: {counts(st, first['prefix'])} things are still on the old install's name (not taken back)")
        if len(on) > 1:
            problems.append(f"Reinstall: {len(on)} devices for this app are on the server")
    if totals(st) != before:
        problems.append(f"Reinstall: Declan's things went from {before} to {totals(st)} (lost or doubled)")
    shot("reinstalled: main screen")
    before = totals(st)
    second = live(st)[-1] if live(st) else None

    # leave Plenty Connect in the app, then join again with a new code (the Plenty Connect row is the first row of
    # every app's settings since 0.20.0; find_scrolling starts from the top, and takes the row, not a heading)
    open_settings()
    n = find_scrolling("Plenty Connect")
    if n is not None:
        tap(n)
        time.sleep(1.5)
        shot("Plenty Connect page")
        d = find_scrolling("Disconnect this app")
        if d is not None:
            tap(d)
            # the dialog's own button (not the row under it)
            ok = next((c for c in nodes(dump()) if c.get("resource-id") == "android:id/button1"), None)
            if ok is not None:
                tap(ok)
            time.sleep(3)
            shot("left Plenty Connect")
            link = sh("node", "--disable-warning=ExperimentalWarning", os.path.join(HERE, "household_check.mjs"), HOUSEHOLD_DIR, "code", timeout=60).strip()
            shell(f"am start -a android.intent.action.VIEW -d '{link}' -p {PKG}")
            time.sleep(4)
            # The real Join button can be below the fold (the "other Plenty apps" list pushes it down), and find()
            # would return a clickable container labelled "Join your Plenty Connect server" whose centre is
            # "Check this server". Scroll to the button whose own label is exactly "Join".
            j = None
            for _ in range(8):
                root_ = dump()
                j = next((c for c in nodes(root_) if c.get("package") == PKG and c.get("clickable") == "true"
                          and label(c).strip().lower() == "join"), None)
                if j is not None:
                    break
                scroll_down(root_)
            shot("join screen")
            if j is not None:
                tap(j)
                time.sleep(6)
                for choice in ("OK", "Done", "Close"):
                    b = find(choice)
                    if b is not None:
                        tap(b)
                        break
            time.sleep(25)
            st = state()
            note(f"- left and joined again: {describe(st)}")
            on = live(st)
            if second and (not on or on[-1]["id"] != second["id"]):
                problems.append("Leave and join again: the app got a new device instead of its own back (its things aren't its own any more)")
            if totals(st) != before:
                problems.append(f"Leave and join again: Declan's things went from {before} to {totals(st)} (lost or doubled)")
        else:
            # say why: the page as it is (not joined shows "Scan a code" instead), with a picture
            shot("Plenty Connect page: no Disconnect this app")
            words = " ".join(label(c) for c in nodes(dump()) if c.get("package") == PKG).lower()
            if "scan" in words and "sync now" not in words:
                problems.append("Leave and join again: the app wasn't joined to Plenty Connect after the reinstall (its Plenty Connect page offers to join)")
            else:
                problems.append("Leave and join again: no \"Disconnect this app\" on the Plenty Connect page (see the picture)")
    else:
        problems.append("Leave and join again: no Plenty Connect page in Settings")
    crash = crashed()
    if crash:
        problems.append(f"CRASH during the scenarios\n```\n{crash}\n```")


def icons():
    note("\n## The icon on the home screen\n")
    shell("input keyevent KEYCODE_HOME")
    time.sleep(1)
    shell(f"input swipe {x(0.5)} {y(0.8)} {x(0.5)} {y(0.17)} 600")
    time.sleep(2)
    shot("app drawer")


def current_screen():
    """What the emulator's screen is set to now: (size override or None, density override or None, font scale, turned)."""
    size = shell("wm size")
    m = re.search(r"Override size: (\d+)x(\d+)", size)
    # no override line when the density asked for is the screen's own (420 on the Pixel 6 profile): that one, then
    d = shell("wm density")
    dens = re.search(r"Override density: (\d+)", d) or re.search(r"Physical density: (\d+)", d)
    try:
        scale = float(shell("settings get system font_scale").strip() or "1")
    except ValueError:
        scale = 1.0
    rot = shell("settings get system user_rotation").strip()
    return ((int(m.group(1)), int(m.group(2))) if m else None, int(dens.group(1)) if dens else None, scale, rot in ("1", "3"))


def apply_size(w, h, density):
    """wm size and density, checked: an emulator just booted sometimes ignores the first try."""
    for _ in range(4):
        shell(f"wm size {w}x{h}")
        shell(f"wm density {density}")
        time.sleep(2)
        size, dens, _, _ = current_screen()
        if size == (w, h) and dens == density:
            return True
    problems.append(f"The screen size {w}x{h} (density {density}) didn't take, so this run checks the normal screen")
    return False


def apply_font_scale(scale):
    for _ in range(4):
        shell(f"settings put system font_scale {scale}")
        time.sleep(1.5)
        if abs(current_screen()[2] - float(scale)) < 0.01:
            return True
    problems.append(f"The text size {scale}x didn't take")
    return False


def set_variant():
    """The screen this run checks on (PLENTY_SCREEN_VARIANT, see the top of this file). Every setting is checked after
    it's made, and the report says the screen as it really is."""
    global VARIANT, FONT_SCALE
    if not VARIANT_GIVEN:
        # set up by the workflow before this ran: keep it, and say which it is
        size, dens, scale, turned = current_screen()
        if scale > 1.05:
            VARIANT, FONT_SCALE = "large-text", f"{scale:g}"
        elif size and min(size) <= 800:
            VARIANT = "small-phone"
        elif size and min(size) >= 1400:
            VARIANT = "tablet"
        elif turned or (size and size[0] > size[1]):
            VARIANT = "sideways"
    else:
        shell("wm size reset; wm density reset; settings put system font_scale 1.0")
        shell("settings put system accelerometer_rotation 0; cmd window user-rotation lock 0")
        if VARIANT == "large-text":
            apply_font_scale(FONT_SCALE)
        elif VARIANT == "small-phone":
            apply_size(720, 1280, 320)
        elif VARIANT == "tablet":
            apply_size(1600, 2560, 320)
        elif VARIANT == "sideways":
            # turning the screen (cmd window user-rotation works on API 34; settings user_rotation doesn't); if the
            # emulator won't turn, a wider-than-tall screen instead
            shell("cmd window user-rotation lock 1")
            time.sleep(2)
            w, h = screen_size()
            if h > w:
                shell("cmd window user-rotation lock 0")
                apply_size(2400, 1080, 420)
    time.sleep(3)
    # changing the screen makes the launcher hang a while: let it settle and answer its "isn't responding"
    shell("input keyevent KEYCODE_HOME")
    time.sleep(2)
    dump()
    screen_size()
    scale = current_screen()[2]
    note(f"Screen: {VARIANT}, {W}x{H}, text {scale:g}x" + ("" if VARIANT_GIVEN else " (set up by the workflow)"))


# PLENTY_ALLOW_SCREENSHOTS=1 (the Household check): before each first start, the made-up person has already answered
# "Allow screenshots in this app?" with Allow. Until it's answered the app hides itself from screenshots, so every
# picture came out black. Each try is noted in <out>/screenshots-allowed.txt; the workflow fails if one didn't take.
ALLOW_SCREENSHOTS = os.environ.get("PLENTY_ALLOW_SCREENSHOTS", "").strip() == "1"
PREFS = ("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n"
         "    <boolean name=\"plenty_screenshots_asked\" value=\"true\" />\n"
         "    <boolean name=\"plenty_secure_screen\" value=\"false\" />\n</map>\n")


def allow_screenshots(pkg):
    """Writes the app's shared_prefs/Prefs.xml (taken over by the Rust apps at their first start) with screenshots
    allowed, through /data/local/tmp (adb exec-in doesn't run a quoted shell line, so it wrote nothing): with run-as
    for a debug build, with su for a release build (not debuggable; the google_apis emulator has su). Then reads it
    back."""
    if not ALLOW_SCREENSHOTS:
        return
    shell(f"am force-stop {pkg}")
    tmp = os.path.join(OUT, "plenty-prefs.xml")
    with open(tmp, "w") as f:
        f.write(PREFS)
    adb("push", tmp, "/data/local/tmp/plenty-prefs.xml")
    os.remove(tmp)
    shell("chmod 644 /data/local/tmp/plenty-prefs.xml")
    shell(f"run-as {pkg} sh -c 'mkdir -p shared_prefs && cp /data/local/tmp/plenty-prefs.xml shared_prefs/Prefs.xml'")
    back = shell(f"run-as {pkg} cat shared_prefs/Prefs.xml")
    how = "run-as"
    if 'plenty_secure_screen" value="false"' not in back:
        how = "su"
        d = f"/data/data/{pkg}"
        shell(f"su 0 sh -c 'mkdir -p {d}/shared_prefs && cp /data/local/tmp/plenty-prefs.xml {d}/shared_prefs/Prefs.xml"
              f" && chown -R $(stat -c %u:%g {d}) {d}/shared_prefs && chmod 771 {d}/shared_prefs"
              f" && chmod 660 {d}/shared_prefs/Prefs.xml && restorecon -R {d}/shared_prefs'")
        back = shell(f"su 0 cat {d}/shared_prefs/Prefs.xml")
    shell("rm -f /data/local/tmp/plenty-prefs.xml")
    ok = 'plenty_secure_screen" value="false"' in back and 'plenty_screenshots_asked" value="true"' in back
    with open(os.path.join(OUT, "screenshots-allowed.txt"), "a") as f:
        f.write(f"{pkg}: {'allowed' if ok else 'FAILED'} ({how})\n")
    if ok:
        note(f"- screenshots allowed in {pkg} before its first start ({how})")
    else:
        problems.append(f"Couldn't allow screenshots in {pkg} before its first start: its pictures will be black")


def roles():
    """An app that can be the phone's texting or calling app (Talk, Messages, Phone) is made it, as people set it up:
    without that, Android won't let it put texts back (and its restore of them can't be checked). Apps that can't hold
    a role are turned down by Android, quietly."""
    for role in ("SMS", "DIALER"):
        shell(f"cmd role add-role-holder --user 0 android.app.role.{role} {PKG} 0 >/dev/null 2>&1")


def main():
    adb("install", "-r", "-g", APK, timeout=300)
    allow_screenshots(PKG)
    roles()
    adb("logcat", "-c", "-b", "all")
    shell("settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0")
    shell("cmd uimode night no")
    # Plenty Files and anything else that asks: All files access; and with PLENTY_SCREEN_PIN=1, a screen lock (PIN
    # 1111) so an app's lock can be tried (off by default: a locked emulator can stop the whole check)
    shell(f"appops set {PKG} MANAGE_EXTERNAL_STORAGE allow")
    if os.environ.get("PLENTY_SCREEN_PIN") == "1":
        shell("locksettings set-pin 1111; svc power stayon true")
    set_variant()
    if CONNECT_APK and HOUSEHOLD:
        join_connect_app()
    if VARIANT != "dim-dark":
        # (dim-dark only checks dark: light is the same as on the normal screen)
        run("light")
    if CONNECT_APK and HOUSEHOLD:
        scenarios()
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
    allow_screenshots(PKG)
    roles()
    shell(f"appops set {PKG} MANAGE_EXTERNAL_STORAGE allow")
    shell("cmd uimode night yes")
    if VARIANT == "dim-dark":
        # dark without true black (true black is the default): set inside the app through its check switch
        launch()
        shell(f"am broadcast -a org.plentysoftware.CHECK -p {PKG} --ez true_black false")
        shell(f"am force-stop {PKG}")
    run("dark (true black)" if VARIANT != "dim-dark" else "dark (not true black)")
    shell("cmd uimode night no")
    icons()
    with open(os.path.join(OUT, "report.md"), "w") as f:
        f.write(f"# Screen check: {PKG}\n\n")
        f.write("## Problems\n\n" + ("\n".join(f"- {p}" for p in problems) if problems else "None found.") + "\n")
        f.write("\n".join(report))
    print(f"{len(problems)} problems")


if __name__ == "__main__":
    main()
