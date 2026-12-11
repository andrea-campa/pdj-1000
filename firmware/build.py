#!/usr/bin/env python3
"""Builds a Y1 firmware with YDJ-1000 built in, from the stock 3.1.2 rom.zip.

    python3 firmware/build.py <stock rom.zip> <out folder>

Only boot.img and logo.bin are changed; every other file, the preloader included, is copied as it is.
The system partition stays stock: Android also loads built-in apps from /vendor/app, and /vendor
is made by the boot image, so the two apps live there. Needs Pillow, and both apps built first.
"""
import gzip
import hashlib
import io
import os
import shutil
import struct
import subprocess
import sys
import time
import zipfile
import zlib

import artwork

HERE = os.path.dirname(os.path.abspath(__file__))
APPS = {"YDJ1000.apk": "../app/build/ydj1000.apk", "YDJ1000Helper.apk": "../helper/build/ydj1000helper.apk"}
# The 3.1.2 preloader. The one in older firmware does not start every Y1, so nothing else is accepted.
PRELOADER, PRELOADER_SHA1 = "preloader_g368_nyx.bin", "86733d90f71e6594531db2454e259743597c8506"
DIR, FILE, LINK = 0o040755, 0o100644, 0o120777
MTK_MAGIC, MTK_HEADER = 0x58881688, 512

def check(ok, message):
    """A safety check that survives python -O; an assert does not."""
    if not ok:
        raise SystemExit(message)


INIT = b"""
# ---- YDJ-1000 ----
# The first of the two start-up animations Android looks for.
on post-fs-data
    symlink /y1/bootanimation.zip /data/local/bootanimation.zip

service y1setup /system/bin/sh /y1/setup.sh first
    class main
    user system
    group system
    oneshot

service y1stock /system/bin/sh /y1/setup.sh stock
    user system
    group system
    disabled
    oneshot

service y1nostock /system/bin/sh /y1/setup.sh nostock
    user system
    group system
    disabled
    oneshot

on property:debug.y1stock=1
    start y1stock

on property:debug.y1stock=0
    start y1nostock
"""
USB = b"""
# YDJ-1000: keep adb on whatever USB mode gets saved
on property:persist.sys.usb.config=mass_storage
    setprop persist.sys.usb.config mass_storage,adb

on property:persist.sys.usb.config=mtp
    setprop persist.sys.usb.config mtp,adb
"""


def read(path):
    with open(os.path.join(HERE, path), "rb") as f:
        return f.read()


# ---- the ramdisk: a gzipped cpio archive behind a 512-byte MediaTek header ----

def unpack(data):
    """[name, mode, body, header fields] for each file, in order."""
    out, i = [], 0
    while True:
        check(data[i:i + 6] == b"070701", "not a cpio archive")
        f = [int(data[i + 6 + 8 * k:i + 14 + 8 * k], 16) for k in range(13)]
        name = data[i + 110:i + 109 + f[11]].decode()
        start = (i + 110 + f[11] + 3) & ~3
        if name == "TRAILER!!!":
            return out
        out.append([name, f[1], data[start:start + f[6]], f])
        i = (start + f[6] + 3) & ~3


def pack(entries):
    out = bytearray()
    for name, mode, body, f in entries + [["TRAILER!!!", 0o644, b"", [0] * 13]]:
        f = list(f)
        f[1], f[4], f[6], f[11] = mode, 1, len(body), len(name) + 1
        for part in (b"070701" + b"".join(b"%08x" % v for v in f) + name.encode() + b"\0", body):
            out += part
            out += b"\0" * (-len(out) % 4)
    return bytes(out + b"\0" * (-len(out) % 512))


def ramdisk(old, bootanimation):
    magic, size = struct.unpack("<II", old[:8])
    check(magic == MTK_MAGIC, "not a MediaTek ramdisk")
    entries = unpack(gzip.decompress(old[MTK_HEADER:MTK_HEADER + size]))
    by_name = {e[0]: e for e in entries}
    usb = b"persist.sys.usb.config=mass_storage"
    prop = by_name["default.prop"]
    if usb + b",adb\n" not in prop[2]:  # an image that already has adb on is fine too
        check(prop[2].count(usb + b"\n") == 1, "default.prop has an unexpected USB setting")
        prop[2] = prop[2].replace(usb + b"\n", usb + b",adb\n")
        by_name["init.usb.rc"][2] = by_name["init.usb.rc"][2].rstrip(b"\n") + b"\n" + USB
    by_name["init.rc"][2] = by_name["init.rc"][2].rstrip(b"\n") + b"\n" + INIT
    inode = max(e[3][0] for e in entries)
    now = int(time.time())

    def add(name, mode, body=b""):
        nonlocal inode
        check(name not in by_name, "duplicate ramdisk entry " + name)
        inode += 1
        entries.append([name, mode, body, [inode, 0, 0, 0, 1, now, 0, 0, 0, 0, 0, 0, 0]])

    # /vendor as a real folder: init's own "symlink /system/vendor /vendor" then does nothing
    add("vendor", DIR)
    add("vendor/lib", LINK, b"/system/vendor/lib")
    add("vendor/firmware", LINK, b"/system/vendor/firmware")
    add("vendor/app", DIR)
    for name, path in APPS.items():
        add("vendor/app/" + name, FILE, read(path))
    # No vendor/overlay here: this Android makes the overlay's map file readable by itself only, and then every
    # app mixes the overlay's resources up with its own and crashes (tried 2026-12-10).
    add("y1", DIR)
    add("y1/setup.sh", FILE, read("setup.sh"))
    add("y1/bootanimation.zip", FILE, bootanimation)
    packed = gzip.compress(pack(entries), 9, mtime=0)
    return old[:4] + struct.pack("<I", len(packed)) + old[8:MTK_HEADER] + packed


def boot_image(old, bootanimation):
    check(old[:8] == b"ANDROID!", "not an Android boot image")
    kernel_size, kernel_addr, size, addr, second, second_addr, tags, page = struct.unpack("<8I", old[8:40])
    check(second == 0, "the boot image has a second stage this builder does not handle")

    def padded(b):
        return b + b"\0" * (-len(b) % page)

    kernel = old[page:page + kernel_size]
    at = page + len(padded(kernel))
    disk = ramdisk(old[at:at + size], bootanimation)
    sha = hashlib.sha1()
    for part in (kernel, disk, b""):
        sha.update(part + struct.pack("<I", len(part)))
    head = bytearray(old[:page])
    head[16:20] = struct.pack("<I", len(disk))
    head[576:608] = sha.digest() + b"\0" * 12
    new = bytes(head) + padded(kernel) + padded(disk)
    print("Boot image: %d of %d KB used" % (len(new) // 1024, len(old) // 1024))
    check(len(new) <= len(old), "too big for the boot partition")
    return new + b"\0" * (len(old) - len(new))


def logo(old, picture):
    """logo.bin holds 39 pictures; the Innioasis one is in it twice, and both become ours."""
    magic, size = struct.unpack("<II", old[:8])
    check(magic == MTK_MAGIC, "not a MediaTek logo image")
    body = old[MTK_HEADER:MTK_HEADER + size]
    count, total = struct.unpack("<II", body[:8])
    starts = list(struct.unpack("<%dI" % count, body[8:8 + 4 * count])) + [total]
    parts = [body[a:b] for a, b in zip(starts, starts[1:])]
    stock = parts[0]
    check(len(zlib.decompress(stock)) == len(picture) and parts.count(stock) == 2, "unexpected stock logo layout")
    parts = [zlib.compress(picture, 9) if p == stock else p for p in parts]
    at, table = 8 + 4 * count, b""
    for p in parts:
        table += struct.pack("<I", at)
        at += len(p)
    body = struct.pack("<II", count, at) + table + b"".join(parts)
    new = old[:4] + struct.pack("<I", len(body)) + old[8:MTK_HEADER] + body
    check(len(new) <= len(old), "logo image is too big")
    return new + b"\0" * (len(old) - len(new))


def check_apk(path, expected_package, expected_cert=None):
    """The two APKs must be real, named correctly, and the helper must carry the platform key."""
    check(os.path.isfile(path), "missing " + path + "; build the apps first")
    try:
        with zipfile.ZipFile(path) as z:
            check("AndroidManifest.xml" in z.namelist(), path + " is not an APK")
    except zipfile.BadZipFile:
        raise SystemExit(path + " is not a ZIP/APK")
    tools = sdk_build_tools()
    badging = run_tool([os.path.join(tools, "aapt2"), "dump", "badging", path])
    if "package: name='" + expected_package + "'" not in badging:
        raise SystemExit(path + " is not " + expected_package)
    if expected_cert is not None:
        certs = run_tool([os.path.join(tools, "apksigner"), "verify", "--print-certs", path])
        if "Signer #1 certificate SHA-256 digest: " + expected_cert not in certs:
            raise SystemExit(path + " is not signed with the platform key")


def sdk_build_tools():
    home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not home:
        for guess in ("/opt/homebrew/share/android-commandlinetools", os.path.expanduser("~/Library/Android/sdk")):
            if os.path.isdir(guess):
                home = guess
                break
    check(home is not None, "set ANDROID_HOME to the Android SDK")
    folder = os.path.join(home, "build-tools")
    check(os.path.isdir(folder), "no build-tools in " + home)
    versions = sorted((os.path.join(folder, v) for v in os.listdir(folder)), reverse=True)
    versions.sort(key=lambda p: [int(x) if x.isdigit() else x for x in os.path.basename(p).split(".")], reverse=True)
    for v in versions:
        if os.path.isfile(os.path.join(v, "aapt2")) and os.path.isfile(os.path.join(v, "apksigner")):
            return v
    raise SystemExit("no aapt2/apksigner in " + folder)


def run_tool(argv):
    try:
        return subprocess.check_output(argv, stderr=subprocess.STDOUT, text=True)
    except (OSError, subprocess.CalledProcessError) as e:
        raise SystemExit("could not run " + os.path.basename(argv[0]) + ": " + str(e))


def check_entries(src):
    """Reject duplicate, absolute and parent-directory entry names, and every preloader but the 3.1.2 one."""
    names = src.namelist()
    check(len(names) == len(set(names)), "the stock zip has duplicate entries")
    for name in names:
        check(not name.startswith(("/", "\\")) and "\\" not in name, "bad path in the stock zip: " + name)
        check(".." not in name.split("/"), "bad path in the stock zip: " + name)
        base = os.path.basename(name).lower()
        if base.startswith("preloader"):
            check(name == PRELOADER, "a package with another preloader is refused: " + name)
    check(PRELOADER in names, "the stock zip has no " + PRELOADER)
    preloader = src.read(PRELOADER)
    check(hashlib.sha1(preloader).hexdigest() == PRELOADER_SHA1, "not the 3.1.2 preloader")


def main():
    if len(sys.argv) != 3:
        raise SystemExit("usage: python3 firmware/build.py <stock rom.zip> <out folder>")
    stock, folder = sys.argv[1:]
    # A new name each time: the Updater unpacks a zip into a folder named after it, and flashes that folder again
    # when it is already there, whatever the zip holds now.
    out = os.path.join(folder, time.strftime("ydj1000-%Y%m%d-%H%M%S_rom.zip"))
    os.makedirs(folder, exist_ok=True)
    app_apk = os.path.abspath(os.path.join(HERE, APPS["YDJ1000.apk"]))
    helper_apk = os.path.abspath(os.path.join(HERE, APPS["YDJ1000Helper.apk"]))
    with zipfile.ZipFile(stock) as src:
        check_entries(src)
        check_apk(app_apk, "app.ydj1000", "f8ec3bcf99c1caae5af6c20d66b8d9ab5fc59f970e5d8ce0d95a8b71399ee150")
        check_apk(helper_apk, "app.ydj1000helper", "c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8")
        new = {"boot.img": boot_image(src.read("boot.img"), artwork.animation()),
               "logo.bin": logo(src.read("logo.bin"), artwork.rgb565(artwork.frame()))}
        part = out + ".part"
        try:
            with zipfile.ZipFile(part, "w", zipfile.ZIP_DEFLATED) as dst:
                for item in src.infolist():
                    if item.filename in new:
                        dst.writestr(item, new[item.filename], zipfile.ZIP_DEFLATED)
                    elif item.is_dir():
                        dst.writestr(item, b"")
                    else:
                        with src.open(item) as a, dst.open(item, "w") as b:
                            while chunk := a.read(1 << 20):
                                b.write(chunk)
            with zipfile.ZipFile(part) as built:
                check(built.testzip() is None, "the built firmware zip is damaged")
            os.replace(part, out)
        except Exception:
            try:
                os.unlink(part)
            except OSError:
                pass
            raise
    print("Built", out)


if __name__ == "__main__":
    main()
