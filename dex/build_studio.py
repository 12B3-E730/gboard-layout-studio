#!/usr/bin/env python3
"""
Builds dex/studio.dex from:
  - dex/stubs/        (compile-time only stubs for Gboard classes, excluded from output)
  - dex/studio_src/   (Java runtime compiler, rule engine, importer/exporter, Studio UI)
  - dex/studio_smali/ (Smali bridge into Gboard's unnamed-package obfuscated classes)
"""

from __future__ import annotations

import os
import re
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


def _version_tuple(text: str) -> tuple[int, ...]:
    return tuple(int(part) for part in re.findall(r"\d+", text))


def _android_sdk_dirs() -> list[Path]:
    raw: list[str] = []
    for env_key in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        val = os.environ.get(env_key)
        if val:
            raw.append(val)
    raw.extend([
        str(Path.home() / "android-sdk"),
        str(Path.home() / "Android" / "Sdk"),
        str(Path.home() / "Library" / "Android" / "sdk"),
    ])
    local_app_data = os.environ.get("LOCALAPPDATA")
    if local_app_data:
        raw.append(str(Path(local_app_data) / "Android" / "Sdk"))
    seen: set[Path] = set()
    out: list[Path] = []
    for entry in raw:
        p = Path(entry).expanduser()
        if p not in seen:
            seen.add(p)
            out.append(p)
    return out


def find_android_jar() -> Path:
    env_jar = os.environ.get("ANDROID_JAR")
    if env_jar:
        p = Path(env_jar).expanduser()
        if p.is_file():
            return p
        raise FileNotFoundError(f"ANDROID_JAR points to missing file: {p}")
    candidates: list[Path] = []
    for sdk in _android_sdk_dirs():
        platforms = sdk / "platforms"
        if platforms.is_dir():
            candidates.extend(platforms.glob("android-*/android.jar"))
    candidates.sort(key=lambda p: _version_tuple(p.parent.name), reverse=True)
    for p in candidates:
        if p.is_file():
            return p
    raise FileNotFoundError(
        "Could not locate android.jar. Set ANDROID_HOME, ANDROID_SDK_ROOT, or ANDROID_JAR."
    )


def find_d8() -> Path:
    env_d8 = os.environ.get("D8_BIN")
    if env_d8:
        p = Path(env_d8).expanduser()
        if p.is_file():
            return p
        raise FileNotFoundError(f"D8_BIN points to missing file: {p}")
    exe_names = ("d8.bat", "d8") if os.name == "nt" else ("d8",)
    candidates: list[Path] = []
    for sdk in _android_sdk_dirs():
        bt_dir = sdk / "build-tools"
        if bt_dir.is_dir():
            for name in exe_names:
                candidates.extend(bt_dir.glob(f"*/{name}"))
    candidates.sort(key=lambda p: _version_tuple(p.parent.name), reverse=True)
    for p in candidates:
        if p.is_file():
            return p
    for name in exe_names:
        which_d8 = shutil.which(name)
        if which_d8:
            return Path(which_d8)
    raise FileNotFoundError(
        "Could not locate d8. Set ANDROID_HOME, ANDROID_SDK_ROOT, D8_BIN, or add d8 to PATH."
    )


def find_apktool_jar() -> Path:
    env_jar = os.environ.get("APKTOOL_JAR")
    if env_jar:
        p = Path(env_jar).expanduser()
        if p.is_file():
            return p
        raise FileNotFoundError(f"APKTOOL_JAR points to missing file: {p}")
    candidates: list[Path] = [
        Path(sys.prefix) / "share" / "apktool" / "apktool.jar",
        Path(sys.prefix) / "share" / "java" / "apktool.jar",
    ]
    which_apktool = shutil.which("apktool")
    if which_apktool:
        bin_path = Path(which_apktool).resolve()
        candidates.extend([
            bin_path.parent / "apktool.jar",
            bin_path.parent.parent / "share" / "apktool" / "apktool.jar",
            bin_path.parent.parent / "share" / "java" / "apktool.jar",
            bin_path.parent.parent / "libexec" / "apktool.jar",
        ])
        try:
            wrapper_text = bin_path.read_text(encoding="utf-8", errors="ignore")
            for m in re.finditer(r"['\"]?(/[^\s'\"]*apktool[^\s'\"]*\.jar)['\"]?", wrapper_text):
                candidates.append(Path(m.group(1)))
        except OSError:
            pass
    candidates.extend([
        Path("/usr/share/apktool/apktool.jar"),
        Path("/usr/local/share/apktool/apktool.jar"),
        Path("/usr/share/java/apktool.jar"),
        Path("/opt/homebrew/share/apktool/apktool.jar"),
    ])
    for p in candidates:
        if p.is_file():
            return p
    raise FileNotFoundError(
        "Could not locate apktool.jar. Set APKTOOL_JAR or install apktool in a standard location."
    )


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

    smali_asm_java = DEX_DIR / "SmaliAsm.java"
    smali_asm_class = DEX_DIR / "SmaliAsm.class"
    if not smali_asm_class.is_file() or smali_asm_java.stat().st_mtime_ns > smali_asm_class.stat().st_mtime_ns:
        run(["javac", "-encoding", "UTF-8", "-cp", str(apktool_jar), str(smali_asm_java)])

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
            "javac", "-encoding", "UTF-8", "-source", "8", "-target", "8", "-Xlint:-options",
            "-bootclasspath", str(android_jar),
            "-d", str(stubs_cls),
            *stub_inputs,
        ])

        # 2. Compile Studio Java sources against stubs
        run([
            "javac", "-encoding", "UTF-8", "-source", "8", "-target", "8", "-Xlint:-options",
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
            "java", "-cp", f"{DEX_DIR}{os.pathsep}{apktool_jar}",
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
