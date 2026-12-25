#!/usr/bin/env python3
"""
Builds dex/studio.dex from:
  - dex/stubs/        (compile-time only stubs for Gboard classes, excluded from output)
  - dex/studio_src/   (Java runtime compiler, rule engine, importer/exporter, Studio UI)
  - dex/studio_smali/ (Smali bridge into Gboard's unnamed-package obfuscated classes)
"""

from __future__ import annotations

import glob
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DEX_DIR = ROOT / "dex"
STUBS_DIR = DEX_DIR / "stubs"
SRC_DIR = DEX_DIR / "studio_src"
SMALI_DIR = DEX_DIR / "studio_smali"
OUT_DEX = DEX_DIR / "studio.dex"


def find_android_jar() -> Path:
    candidates = [
        Path("/data/data/com.termux/files/home/android-sdk/platforms/android-36/android.jar"),
    ]
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or str(Path.home() / "android-sdk")
    candidates.extend(sorted((Path(sdk) / "platforms").glob("android-*/android.jar"), reverse=True))
    for p in candidates:
        if p.is_file():
            return p
    raise FileNotFoundError("Could not locate android.jar in android-sdk/platforms")


def find_d8() -> Path:
    candidates = [
        Path("/data/data/com.termux/files/home/android-sdk/build-tools/35.0.0/d8"),
    ]
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or str(Path.home() / "android-sdk")
    candidates.extend(sorted((Path(sdk) / "build-tools").glob("*/d8"), reverse=True))
    for p in candidates:
        if p.is_file():
            return p
    which_d8 = shutil.which("d8")
    if which_d8:
        return Path(which_d8)
    raise FileNotFoundError("Could not locate d8 in android-sdk/build-tools")


def find_apktool_jar() -> Path:
    for p in (
        Path("/data/data/com.termux/files/usr/share/apktool/apktool.jar"),
        Path("/usr/share/apktool/apktool.jar"),
    ):
        if p.is_file():
            return p
    raise FileNotFoundError("Could not locate apktool.jar")


def run(cmd: list[str]) -> None:
    res = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    if res.returncode != 0:
        raise RuntimeError(f"Command failed ({res.returncode}): {' '.join(cmd)}\n{res.stdout}")
    if res.stdout.strip():
        print(res.stdout.rstrip())


def build() -> Path:
    android_jar = find_android_jar()
    d8_bin = find_d8()
    apktool_jar = find_apktool_jar()

    if not (DEX_DIR / "SmaliAsm.class").is_file():
        run(["javac", "-cp", str(apktool_jar), str(DEX_DIR / "SmaliAsm.java")])

    stub_files = sorted(str(p) for p in STUBS_DIR.rglob("*.java"))
    src_files = sorted(str(p) for p in SRC_DIR.rglob("*.java"))
    smali_files = sorted(str(p) for p in SMALI_DIR.rglob("*.smali"))

    if not stub_files:
        raise RuntimeError("No Java files found under dex/stubs")
    if not src_files:
        raise RuntimeError("No Java files found under dex/studio_src")
    if not smali_files:
        raise RuntimeError("No Smali files found under dex/studio_smali")

    with tempfile.TemporaryDirectory(prefix="studio_build_") as tmp:
        tmp_path = Path(tmp)
        stubs_cls = tmp_path / "stubs_cls"
        studio_cls = tmp_path / "studio_cls"
        d8_out = tmp_path / "d8_out"
        stubs_cls.mkdir()
        studio_cls.mkdir()
        d8_out.mkdir()

        # 1. Compile Gboard stubs (compile-time only) against real StudioHostedKeyboard contract
        hosted_iface = SRC_DIR / "com" / "custom" / "gboard" / "StudioHostedKeyboard.java"
        stub_inputs = list(stub_files)
        if hosted_iface.is_file():
            stub_inputs.append(str(hosted_iface))
        run([
            "javac", "-source", "8", "-target", "8", "-Xlint:-options",
            "-bootclasspath", str(android_jar),
            "-d", str(stubs_cls),
            *stub_inputs,
        ])

        # 2. Compile Studio Java sources against stubs
        run([
            "javac", "-source", "8", "-target", "8", "-Xlint:-options",
            "-bootclasspath", str(android_jar),
            "-cp", str(stubs_cls),
            "-d", str(studio_cls),
            *src_files,
        ])

        # 3. Zip ONLY studio classes (never stubs!)
        studio_jar = tmp_path / "studio_classes.jar"
        with zipfile.ZipFile(studio_jar, "w", compression=zipfile.ZIP_STORED) as zf:
            for cls_file in sorted(studio_cls.rglob("*.class")):
                zf.write(cls_file, cls_file.relative_to(studio_cls).as_posix())

        # 4. Assemble Studio Smali bridge
        smali_dex = tmp_path / "studio_smali.dex"
        run([
            "java", "-cp", f"{DEX_DIR}:{apktool_jar}",
            "SmaliAsm", "21", str(smali_dex), str(SMALI_DIR),
        ])

        # 5. Merge Java bytecode + Smali DEX via d8
        run([
            str(d8_bin),
            "--min-api", "29",
            "--lib", str(android_jar),
            "--output", str(d8_out),
            str(studio_jar),
            str(smali_dex),
        ])

        merged_dex = d8_out / "classes.dex"
        if not merged_dex.is_file():
            raise RuntimeError("d8 did not produce classes.dex")
        if list(d8_out.glob("classes2.dex")):
            raise RuntimeError("studio.dex unexpectedly overflowed into multiple DEX files")

        shutil.copyfile(merged_dex, OUT_DEX)

    print(f"Built {OUT_DEX} ({OUT_DEX.stat().st_size:,} bytes) from {len(src_files)} Java + {len(smali_files)} Smali files.")
    return OUT_DEX


if __name__ == "__main__":
    build()
