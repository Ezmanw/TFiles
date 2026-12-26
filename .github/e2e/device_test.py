"""Uses the release APK on a running emulator the way a person would, through adb."""
import re
import subprocess
import sys
import time
import zipfile
import xml.etree.ElementTree as ET
from pathlib import Path

APP = "dev.tfiles.app"
SAMPLE = "dev.tfiles.app.debug"  # The debug build doubles as an app to install.
SHIZUKU = "moe.shizuku.privileged.api"
OUT = Path("device-results")
OUT.mkdir(exist_ok=True)


def adb(*args, check=True):
    done = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=120)
    if check and done.returncode:
        raise RuntimeError(f"adb {args}: {done.stdout}{done.stderr}")
    return done.stdout


def shell(command, check=True):
    return adb("shell", command, check=check)


def nodes():
    shell("uiautomator dump /data/local/tmp/ui.xml", check=False)
    try:
        return list(ET.fromstring(shell("cat /data/local/tmp/ui.xml")).iter("node"))
    except ET.ParseError:
        return []


def label(node):
    return node.get("text") or node.get("content-desc") or ""


def middle(node):
    x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", node.get("bounds")))
    return (x1 + x2) // 2, (y1 + y2) // 2


def find(pattern, timeout=20):
    end = time.time() + timeout
    while True:
        found = [n for n in nodes() if re.fullmatch(pattern, label(n))]
        if found:
            return found[0]
        if time.time() > end:
            raise AssertionError(f"Not on screen: {pattern}. There is: {[label(n) for n in nodes() if label(n)]}")


def tap(pattern, timeout=20):
    x, y = middle(find(pattern, timeout))
    shell(f"input tap {x} {y}")


def shoot(name):
    with open(OUT / f"{name}.png", "wb") as file:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=file, timeout=60)


def installed(package):
    return f"package:{package}\n" in shell(f"pm list packages {package}")


def wait_until(what, condition, timeout=40):
    end = time.time() + timeout
    while not condition():
        if time.time() > end:
            raise AssertionError(f"Never happened: {what}")
        time.sleep(1)


def open_app():
    shell(f"am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n {APP}/.MainActivity")


def starts_in_downloads_newest_first():
    shell("mkdir -p /sdcard/Download/Stuff && echo hi > /sdcard/Download/Stuff/inside.txt")
    shell("echo old > /sdcard/Download/old.txt && touch -d 2024-01-01T00:00:00 /sdcard/Download/old.txt")
    adb("push", "apk/TFiles-debug.apk", "/sdcard/Download/sample.apk")
    shell("touch /sdcard/Download/sample.apk")
    open_app()
    find("Newest first")
    assert middle(find("sample.apk"))[1] < middle(find("old.txt"))[1], "Newest isn't first"
    shoot("downloads")


def reopening_keeps_one_copy():
    tap("Stuff")
    find("inside.txt")
    shell("input keyevent HOME")
    open_app()
    find("inside.txt")
    ours = len(re.findall(rf"\* Hist\s+#\d+: ActivityRecord\{{\S+ \S+ {re.escape(APP)}/", shell("dumpsys activity activities")))
    assert ours == 1, f"{ours} copies of the activity are open"
    shell("input keyevent BACK")
    find("sample.apk")


def new_files_appear_live():
    shell("echo new > /sdcard/Download/arrived.txt")
    find("arrived.txt", timeout=10)


def installs_through_android():
    shell(f"appops set {APP} REQUEST_INSTALL_PACKAGES allow")
    tap("Install")
    # Android's own confirmation, which has the same button in a different app.
    wait_until("Android asks to confirm", lambda: any(
        n.get("package", "").endswith("packageinstaller") and label(n) == "Install" for n in nodes()))
    shoot("android-confirms")
    x, y = middle(next(n for n in nodes() if n.get("package", "").endswith("packageinstaller") and label(n) == "Install"))
    shell(f"input tap {x} {y}")
    wait_until("the app is installed", lambda: installed(SAMPLE))
    adb("uninstall", SAMPLE)


def connects_to_shizuku():
    adb("install", "-g", "apk/shizuku.apk")
    path = shell(f"pm path {SHIZUKU}").strip().removeprefix("package:").rsplit("/", 1)[0]
    print(shell(f"{path}/lib/x86_64/libshizuku.so", check=False)[-600:])
    shell("mkdir -p /sdcard/Android/data/com.example.game/files && echo save > /sdcard/Android/data/com.example.game/files/save.dat")
    open_app()
    tap("Places")
    find("Downloads")
    shell("input swipe 540 1900 540 500 300")
    tap("App data")
    find("Android hides this folder")
    shoot("needs-shizuku")
    tap("Allow")
    tap("(?i)allow all the time|allow")
    find(re.escape("com.example.game"), timeout=40)
    shoot("app-data")


def reads_and_writes_app_data():
    tap(re.escape("com.example.game"))
    tap("files")
    x, y = middle(find(re.escape("save.dat")))
    shell(f"input swipe {x} {y} {x} {y} 900")
    tap("Copy")
    shell("pm grant dev.tfiles.app android.permission.POST_NOTIFICATIONS")
    tap("Copy 1 here")
    copy = "/sdcard/Android/data/com.example.game/files/save (1).dat"
    wait_until("the copy exists", lambda: shell(f"cat '{copy}'", check=False).strip() == "save")
    find(re.escape("save (1).dat"))


def installs_silently_with_shizuku():
    shell(f"am start -W -a android.intent.action.VIEW_DOWNLOADS -n {APP}/.MainActivity")
    find("sample.apk")
    tap("Install")
    wait_until("the app is installed without asking", lambda: installed(SAMPLE))
    find("Installed")
    shoot("installed")


def extracts_and_installs_a_shared_zip():
    adb("uninstall", SAMPLE)
    with zipfile.ZipFile("apk/shared.zip", "w", zipfile.ZIP_DEFLATED) as file:
        file.write("apk/TFiles-debug.apk", "from-zip.apk")
    adb("push", "apk/shared.zip", "/sdcard/Documents/shared.zip")
    shell("content call --uri content://media --method scan_file --arg /sdcard/Documents/shared.zip", check=False)
    row = shell("content query --uri content://media/external/file --projection _id --where \"_display_name='shared.zip'\"")
    number = re.search(r"_id=(\d+)", row).group(1)
    shell("am start -W -a android.intent.action.SEND -t application/zip --grant-read-uri-permission "
          f"--eu android.intent.extra.STREAM content://media/external/file/{number} -n {APP}/.MainActivity")
    find("Extract shared.zip")
    tap("Straight into Downloads")
    tap("Install apps when done")
    shoot("extract")
    tap("Extract and install")
    wait_until("the app from the zip is installed", lambda: installed(SAMPLE))
    assert "from-zip.apk" in shell("ls /sdcard/Download")
    find("from-zip.apk")


def hides_folders():
    tap(r"Folders · \d+")
    wait_until("the folders are hidden", lambda: not any(label(n) == "Stuff" for n in nodes()))
    shoot("folders-hidden")


def survives():
    crashes = shell("logcat -d -b crash")
    (OUT / "crashes.txt").write_text(crashes)
    assert APP not in crashes, crashes[-3000:]
    frozen = [line for line in adb("logcat", "-d").splitlines() if f"ANR in {APP}" in line]
    assert not frozen, frozen


# A slow emulator's own apps can freeze, and Android's message about it covers everything.
# survives() still notices when it's TFiles that froze.
shell("settings put global hide_error_dialogs 1")
if any(label(n) == "Wait" for n in nodes()):
    tap("Wait")
adb("install", "apk/TFiles.apk")
shell(f"appops set {APP} MANAGE_EXTERNAL_STORAGE allow")
failed = []
for step in [
    starts_in_downloads_newest_first, reopening_keeps_one_copy, new_files_appear_live, installs_through_android,
    connects_to_shizuku, reads_and_writes_app_data, installs_silently_with_shizuku,
    extracts_and_installs_a_shared_zip, hides_folders, survives,
]:
    try:
        step()
        print("PASS", step.__name__, flush=True)
    except Exception as error:  # Later steps still say something useful.
        failed.append(step.__name__)
        print("FAIL", step.__name__, error, flush=True)
        shoot(f"FAILED-{step.__name__}")
(OUT / "logcat.txt").write_text(adb("logcat", "-d"))
sys.exit(f"Failed: {', '.join(failed)}" if failed else 0)
