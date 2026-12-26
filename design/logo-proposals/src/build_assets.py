#!/usr/bin/env python3
"""Build three restrained Vela logo candidates as layered SVG / PNG assets.

The simple set deliberately avoids glows, drop shadows, sparkles and ornament:
  · 05-paper  — warm paper, a flat two-piece ink V
  · 06-cobalt — near-flat cobalt, one white twin-sail V
  · 07-moon   — ink black, a bone-white crescent with a V-shaped cut-out
All foreground artwork sits inside Android's 66dp adaptive-icon safe circle.
"""

from __future__ import annotations

import os
from pathlib import Path
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[1]
REPO = ROOT.parents[1]
LAYERS = ROOT / "layers"
EXPORTS = ROOT / "exports"
CANDIDATES = ROOT / "candidates"


def fontconfig_file() -> Path:
    tmp = ROOT / "tmp"
    cache = tmp / "font-cache"
    tmp.mkdir(parents=True, exist_ok=True)
    cache.mkdir(parents=True, exist_ok=True)
    conf = f"""<?xml version="1.0"?>
<!DOCTYPE fontconfig SYSTEM "urn:fontconfig:fonts.dtd">
<fontconfig>
  <dir>/usr/share/fonts</dir>
  <dir>/usr/local/share/fonts</dir>
  <dir>{ROOT / 'fonts' / 'installed'}</dir>
  <cachedir>{cache}</cachedir>
  <config><rescan><int>0</int></rescan></config>
</fontconfig>
"""
    path = tmp / "fonts.conf"
    path.write_text(conf, encoding="utf-8")
    return path


SQUIRCLE_CLIP = '    <clipPath id="sqcut"><rect width="1024" height="1024" rx="232"/></clipPath>'


# ---------------------------------------------------------------------------
# 05 · 纸帆 / PAPER
# ---------------------------------------------------------------------------
PAPER_DEFS = """
    <linearGradient id="paper_bg" x1="150" y1="60" x2="880" y2="980" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#F9F6EF"/><stop offset="1" stop-color="#EEE8DD"/>
    </linearGradient>
"""
PAPER_BG = """
    <rect width="1024" height="1024" fill="url(#paper_bg)"/>
    <!-- one tone-on-tone paper disc; background layer, flat fill -->
    <circle cx="512" cy="512" r="258" fill="#EAE4D8"/>
"""
PAPER_FG = """
    <g transform="translate(512 512) scale(0.90) translate(-512 -512)">
      <path d="M322 226 L246 598 L510 784 L478 552 Z" fill="#12213A"/>
      <path d="M706 286 L778 592 L510 784 L548 548 Z" fill="#12213A"/>
      <path d="M706 286 L548 548 L608 602 Z" fill="#2C405C"/>
    </g>
"""


# ---------------------------------------------------------------------------
# 06 · 蓝帆 / COBALT
# ---------------------------------------------------------------------------
COBALT_DEFS = """
    <linearGradient id="cobalt_bg" x1="140" y1="40" x2="900" y2="990" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#1953F2"/><stop offset="1" stop-color="#2B69FF"/>
    </linearGradient>
"""
COBALT_BG = """
    <rect width="1024" height="1024" fill="url(#cobalt_bg)"/>
"""
COBALT_FG = """
    <g transform="translate(512 512) scale(0.90) translate(-512 -512)">
      <path d="M512 760 C438 618 368 470 308 270 C262 428 252 592 512 760 Z" fill="#FFFFFF"/>
      <path d="M512 760 C580 624 640 484 692 310 C750 454 768 606 512 760 Z" fill="#EAF1FF"/>
    </g>
"""


# ---------------------------------------------------------------------------
# 07 · 墨月 / MOON
# ---------------------------------------------------------------------------
MOON_DEFS = """
    <linearGradient id="moon_bg" x1="140" y1="50" x2="900" y2="990" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#171B20"/><stop offset="1" stop-color="#0D1014"/>
    </linearGradient>
    <mask id="moon_cut" maskUnits="userSpaceOnUse" x="0" y="0" width="1024" height="1024">
      <circle cx="512" cy="500" r="228" fill="#FFFFFF"/>
      <path d="M212 80 L812 80 L512 690 Z" fill="#000000"/>
    </mask>
"""
MOON_BG = """
    <rect width="1024" height="1024" fill="url(#moon_bg)"/>
"""
MOON_FG = """
    <g transform="translate(512 512) scale(1.0) translate(-512 -512)">
      <rect width="1024" height="1024" fill="#F4EFE4" mask="url(#moon_cut)"/>
    </g>
"""


CANDIDATE_DEFS = {
    "05-paper": {"defs": PAPER_DEFS, "bg": PAPER_BG, "fg": PAPER_FG},
    "06-cobalt": {"defs": COBALT_DEFS, "bg": COBALT_BG, "fg": COBALT_FG},
    "07-moon": {"defs": MOON_DEFS, "bg": MOON_BG, "fg": MOON_FG},
}


def svg_open() -> str:
    return '<svg xmlns="http://www.w3.org/2000/svg" width="1024" height="1024" viewBox="0 0 1024 1024">\n'


def build_svgs() -> None:
    LAYERS.mkdir(parents=True, exist_ok=True)
    EXPORTS.mkdir(parents=True, exist_ok=True)
    for cid, c in CANDIDATE_DEFS.items():
        cdir = CANDIDATES / cid
        cdir.mkdir(parents=True, exist_ok=True)
        composite = (
            svg_open()
            + "  <defs>\n"
            + c["defs"]
            + SQUIRCLE_CLIP
            + "\n  </defs>\n"
            + '  <g clip-path="url(#sqcut)">\n'
            + c["bg"]
            + c["fg"]
            + "  </g>\n</svg>\n"
        )
        (cdir / "icon.svg").write_text(composite, encoding="utf-8")
        bg = svg_open() + "  <defs>\n" + c["defs"] + "\n  </defs>\n" + c["bg"] + "</svg>\n"
        (LAYERS / f"{cid}-background.svg").write_text(bg, encoding="utf-8")
        fg = svg_open() + "  <defs>\n" + c["defs"] + "\n  </defs>\n" + c["fg"] + "</svg>\n"
        (LAYERS / f"{cid}-foreground.svg").write_text(fg, encoding="utf-8")


def render_assets() -> None:
    env = os.environ.copy()
    env["FONTCONFIG_FILE"] = str(fontconfig_file())
    for cid in CANDIDATE_DEFS:
        cdir = CANDIDATES / cid
        subprocess.run(["rsvg-convert", str(cdir / "icon.svg"), "-o", str(cdir / "icon.png")], check=True, env=env)
        subprocess.run(
            ["rsvg-convert", str(cdir / "icon.svg"), "-w", "512", "-o", str(EXPORTS / f"{cid}-icon-512.png")],
            check=True,
            env=env,
        )
        for layer in ("background", "foreground"):
            subprocess.run(
                [
                    "rsvg-convert",
                    str(LAYERS / f"{cid}-{layer}.svg"),
                    "-o",
                    str(LAYERS / f"{cid}-{layer}.png"),
                ],
                check=True,
                env=env,
            )
    shutil.copyfile(REPO / "app/src/main/res/mipmap-xxhdpi/ic_launcher.png", ROOT / "exports" / "current-logo.png")
    print("Rendered 3 simple candidate icon sets.")


if __name__ == "__main__":
    build_svgs()
    render_assets()
