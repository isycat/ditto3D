"""Writes the licences of the Rust packages in the mesh kernel and the renderer: python3 rust-packages.py KERNEL WGPU_NATIVE

KERNEL is a checkout of dittoMESH-kernel, WGPU_NATIVE one of wgpu-native at the release that ditto3D-renderer builds, with its
patches applied. Run it when either takes other packages. Each licence text is written once, after the packages it is for."""
import pathlib
import re
import subprocess
import sys

TARGETS = {"x86_64-pc-windows-gnu": "vulkan", "x86_64-unknown-linux-gnu": "vulkan", "aarch64-apple-darwin": "metal"}
# These run while the program is built and leave nothing of themselves in it.
BUILD_ONLY = {"heck", "litrs", "proc-macro2", "quote", "rustversion", "syn", "unicode-ident"}
# Packages that name the MIT licence and come without its text.
WITHOUT_TEXT = {
    "block": "Copyright (c) Steven Sheldon", "malloc_buf": "Copyright (c) Steven Sheldon",
    "block2": "Copyright (c) Steven Sheldon, Mads Marquart", "objc2": "Copyright (c) Steven Sheldon, Mads Marquart",
    "objc2-encode": "Copyright (c) Steven Sheldon, Mads Marquart", "objc2-foundation": "Copyright (c) Steven Sheldon, Mads Marquart",
    "naga": "Copyright (c) 2021 The gfx-rs developers", "wgpu-hal": "Copyright (c) 2021 The gfx-rs developers",
}
HERE = pathlib.Path(__file__).resolve().parent


def packages(directory, arguments, target):
    listed = subprocess.run(
        ["cargo", "tree", "-e", "normal", "--prefix", "none", "-f", "{p}|{l}", "--target", target, *arguments],
        cwd=directory, check=True, capture_output=True, text=True).stdout
    for line in listed.splitlines():
        package, licence = line.replace(" (*)", "").split("|")
        name, version, *rest = package.split()
        if rest or name in BUILD_ONLY:  # a macro, or a package of the checkout itself
            continue
        yield name, version[1:], licence


def text_of(directory, name, mit):
    files = [f for f in sorted(directory.iterdir()) if f.is_file() and re.search("licen[cs]e|copying", f.name, re.I)]
    for wanted in ("mit", "zlib|isc|bsd", ""):
        for file in files:
            if re.search(wanted, file.name, re.I) and "apache" not in file.name.lower():
                text = file.read_text(encoding="utf-8", errors="replace").replace("\r\n", "\n").strip("\n")
                if len(text) > 200 and "Apache License" not in text[:400]:
                    return text
    return f"{WITHOUT_TEXT[name]}\n\n{mit}" if name in WITHOUT_TEXT else None


def main(kernel, renderer):
    found = set()
    for target, backend in TARGETS.items():
        found.update(packages(kernel, ["--locked", "-p", "dittomesh-ffi"], target))
        found.update(packages(renderer, ["--no-default-features", "--features", f"wgsl,{backend}"], target))
    sources = next((pathlib.Path.home() / ".cargo/registry/src").iterdir())
    mit = (HERE / "licenses/open-sbsar.txt").read_text()
    mit = mit[mit.index("Permission is hereby granted"):].strip()
    groups, apache, free = {}, [], []
    for name, version, licence in sorted(found):
        text = text_of(sources / f"{name}-{version}", name, mit) if "MIT" in licence or "Apache" not in licence else None
        if text:
            groups.setdefault(" ".join(text.split()), (text, []))[1].append(f"{name} {version}")
        elif "Apache" in licence:
            apache.append(f"{name} {version}")
        elif licence == "CC0-1.0":
            free.append(f"{name} {version}")
        else:
            sys.exit(f"{name} {version} ({licence}) has no licence text")
    parts = [
        "Rust packages in the mesh kernel (dittomesh) and in the renderer's WebGPU library (wgpu-native).",
        "Under the Apache License 2.0:\n" + ", ".join(apache),
        "Given to everyone (CC0 1.0):\n" + ", ".join(free),
    ]
    for text, names in groups.values():
        title = ", ".join(names)
        parts.append(f"{title}\n{'=' * min(len(title), 100)}\n\n{text}")
    (HERE / "licenses/rust-packages.txt").write_text("\n\n".join(parts) + "\n", encoding="utf-8")


main(*map(pathlib.Path, sys.argv[1:]))
