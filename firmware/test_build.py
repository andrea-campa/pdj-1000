#!/usr/bin/env python3
"""Checks the firmware builder's safety gates without a stock rom or a flash.

The real builder needs a stock 3.1.2 rom.zip and both built APKs. These tests only need
the preloader path, so they use a small synthetic archive and a wrong preloader.
"""
import os
import subprocess
import sys
import tempfile
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
BUILDER = os.path.join(HERE, "build.py")
PRELOADER = "preloader_g368_nyx.bin"


def run(path, *extra):
    return subprocess.run([sys.executable, *extra, BUILDER, path, tempfile.mkdtemp()],
                          stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)


def archive(path, entries):
    with zipfile.ZipFile(path, "w") as z:
        for name, data in entries:
            z.writestr(name, data)


def main():
    with tempfile.TemporaryDirectory() as tmp:
        wrong = os.path.join(tmp, "wrong.zip")
        archive(wrong, [(PRELOADER, b"not the 3.1.2 preloader")])
        for extra in ((), ("-O",)):
            r = run(wrong, *extra)
            assert r.returncode != 0, "a wrong preloader was accepted" + (" under -O" if extra else "")
            assert "preloader" in (r.stdout or "").lower(), r.stdout or ""

        duplicate = os.path.join(tmp, "duplicate.zip")
        with zipfile.ZipFile(duplicate, "w") as z:
            z.writestr(PRELOADER, b"one")
            z.writestr(PRELOADER, b"two")
        r = run(duplicate)
        assert r.returncode != 0 and "duplicate" in (r.stdout or "").lower(), r.stdout or ""

        escape = os.path.join(tmp, "escape.zip")
        archive(escape, [(PRELOADER, b"one"), ("../escape.txt", b"x")])
        r = run(escape)
        assert r.returncode != 0 and "path" in (r.stdout or "").lower(), r.stdout or ""

        no_preloader = os.path.join(tmp, "nopreloader.zip")
        archive(no_preloader, [("boot.img", b"x")])
        r = run(no_preloader)
        assert r.returncode != 0 and "preloader" in (r.stdout or "").lower(), r.stdout or ""
    print("firmware/build.py safety checks passed")


if __name__ == "__main__":
    main()
