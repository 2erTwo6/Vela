#!/usr/bin/env python3
"""Render a quiet, looping layered-icon motion study for the simple set.

No glows, sparkles or colour pulses: only very small, independent movement of
the background layer and the foreground mark. 60 frames @ 20 fps = 3 s loop.
"""

from __future__ import annotations

import math
import os
from pathlib import Path
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "src"))
from build_assets import CANDIDATE_DEFS, fontconfig_file  # noqa: E402

FRAMES = ROOT / "tmp" / "motion-frames"
MOTION = ROOT / "motion"
W, H = 1500, 600
ICON = 288
CENTERS = [290, 750, 1210]
TOP = 154

CARDS = [
    {"id": "05-paper", "no": "05", "cn": "纸帆", "en": "PAPER", "accent": "#2C405C", "sub": "纸底轻移 · 墨帆微浮"},
    {"id": "06-cobalt", "no": "06", "cn": "蓝帆", "en": "COBALT", "accent": "#1953F2", "sub": "蓝底轻移 · 双帆微浮"},
    {"id": "07-moon", "no": "07", "cn": "墨月", "en": "MOON", "accent": "#202A35", "sub": "夜色轻移 · 月牙微转"},
]


def layer_transforms(cid: str, t: float):
    if cid == "05-paper":
        bg = dict(dx=9 * math.sin(t + 0.15), dy=4 * math.cos(t), rot=0.8 * math.sin(t), sc=1.052 + 0.006 * math.sin(t + 0.4))
        fg = dict(dx=1.5 * math.sin(t + 0.3), dy=-7 * math.cos(t), rot=1.0 * math.sin(t + 0.4), sc=1.0 + 0.006 * math.cos(t + 0.2))
    elif cid == "06-cobalt":
        bg = dict(dx=6 * math.sin(t), dy=4 * math.cos(t + 0.2), rot=0.85 * math.sin(t + 0.25), sc=1.052 + 0.005 * math.sin(t))
        fg = dict(dx=1.5 * math.sin(t + 0.4), dy=-7 * math.cos(t + 0.15), rot=1.0 * math.sin(t + 0.45), sc=1.0 + 0.008 * math.cos(t + 0.1))
    else:
        bg = dict(dx=5 * math.sin(t + 0.2), dy=4 * math.cos(t), rot=0.6 * math.sin(t), sc=1.05 + 0.004 * math.sin(t + 0.3))
        fg = dict(dx=1.8 * math.sin(t + 0.2), dy=-4.5 * math.cos(t + 0.25), rot=3.0 * math.sin(t + 0.35), sc=1.0 + 0.012 * math.cos(t + 0.4))

    def tf(v):
        return (
            f"translate(512 512) rotate({v['rot']:.3f}) scale({v['sc']:.4f}) "
            f"translate({v['dx']:.2f} {v['dy']:.2f}) translate(-512 -512)"
        )

    return tf(bg), tf(fg)


def make_frame(i: int, n: int) -> str:
    t = 2 * math.pi * i / n
    defs = [
    ]
    for idx, c in enumerate(CARDS):
        cx = CENTERS[idx]
        ix = cx - ICON / 2
        rc = 232 * ICON / 1024
        defs.append(f'<clipPath id="clip{idx}"><rect x="{ix}" y="{TOP}" width="{ICON}" height="{ICON}" rx="{rc:.2f}"/></clipPath>')
        defs.append(CANDIDATE_DEFS[c["id"]]["defs"])
    parts = [
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">',
        "<defs>" + "".join(defs) + "</defs>",
        f'<rect width="{W}" height="{H}" fill="#F9F8F4"/>',
        # modest header
        '<circle cx="73" cy="59" r="3.6" fill="#172230"/>',
        '<text x="86" y="63" font-family="Sora, sans-serif" font-size="11.5" font-weight="600" letter-spacing="2.1" fill="#687583">VELA / MOTION STUDY</text>',
        '<text x="70" y="112" font-family="Noto Sans CJK SC, sans-serif" font-size="35" font-weight="700" letter-spacing="1" fill="#172230">双层图标 · 轻动效预览</text>',
        '<text x="1430" y="108" text-anchor="end" font-family="Noto Sans CJK SC, sans-serif" font-size="13.5" letter-spacing="0.6" fill="#7D8894">背景层与前景层独立运动，均为 3 秒循环</text>',
        '<line x1="70" y1="133" x2="1430" y2="133" stroke="#E1E1DB"/>',
    ]
    for idx, c in enumerate(CARDS):
        cx = CENTERS[idx]
        ix = cx - ICON / 2
        scale = ICON / 1024
        bg_tf, fg_tf = layer_transforms(c["id"], t)
        art = CANDIDATE_DEFS[c["id"]]
        parts.append(
            f'<g clip-path="url(#clip{idx})">'
            f'<g transform="translate({ix} {TOP}) scale({scale:.6f})">'
            f'<g transform="{bg_tf}">{art["bg"]}</g>'
            f'<g transform="{fg_tf}">{art["fg"]}</g>'
            f'</g></g>'
        )
        parts.append(
            f'<circle cx="{cx - 55}" cy="491" r="3.8" fill="{c["accent"]}"/>'
            f'<text x="{cx - 43}" y="500" font-family="Sora, Noto Sans CJK SC, sans-serif" font-size="23" font-weight="700" letter-spacing="0.8" fill="#172230">{c["no"]} {c["cn"]}</text>'
        )
        parts.append(
            f'<text x="{cx}" y="534" text-anchor="middle" font-family="Noto Sans CJK SC, sans-serif" font-size="14" letter-spacing="0.5" fill="#6F7D8B">{c["sub"]}</text>'
        )
    parts.extend(
        [
            '<line x1="70" y1="558" x2="1430" y2="558" stroke="#E1E1DB"/>',
            '<text x="70" y="583" font-family="Noto Sans CJK SC, sans-serif" font-size="12.5" letter-spacing="0.4" fill="#8994A0">样片只演示两层如何分工；实际桌面效果取决于系统启动器。</text>',
            '<text x="1430" y="583" text-anchor="end" font-family="Sora, sans-serif" font-size="10.5" font-weight="600" letter-spacing="1.8" fill="#929CA7">TWO LAYERS · THREE SECONDS</text>',
            "</svg>",
        ]
    )
    return "\n".join(parts)


def main() -> None:
    FRAMES.mkdir(parents=True, exist_ok=True)
    MOTION.mkdir(parents=True, exist_ok=True)
    for old in list(FRAMES.glob("frame-*")):
        old.unlink()
    env = os.environ.copy()
    env["FONTCONFIG_FILE"] = str(fontconfig_file())
    n = 60
    for i in range(n):
        svg = FRAMES / f"frame-{i:03d}.svg"
        png = FRAMES / f"frame-{i:03d}.png"
        svg.write_text(make_frame(i, n), encoding="utf-8")
        subprocess.run(["rsvg-convert", str(svg), "-o", str(png)], check=True, env=env)
        if i == 0:
            shutil.copyfile(png, MOTION / "motion-preview-poster.png")
    subprocess.run(
        [
            "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
            "-framerate", "20", "-i", str(FRAMES / "frame-%03d.png"),
            "-c:v", "libx264", "-preset", "slow", "-crf", "17", "-pix_fmt", "yuv420p",
            "-movflags", "+faststart", "-an", str(MOTION / "motion-preview.mp4"),
        ],
        check=True,
    )
    gif_filter = (
        "scale=1200:-1:flags=lanczos,split[a][b];"
        "[a]palettegen=max_colors=160:stats_mode=diff[p];"
        "[b][p]paletteuse=dither=sierra2_4a:diff_mode=rectangle"
    )
    subprocess.run(
        [
            "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
            "-framerate", "20", "-i", str(FRAMES / "frame-%03d.png"),
            "-filter_complex", f"[0:v]select='not(mod(n,2))',setpts=N/(10*TB),{gif_filter}",
            "-r", "10", "-loop", "0", str(MOTION / "motion-preview.gif"),
        ],
        check=True,
    )
    for name in ("motion-preview.gif", "motion-preview.mp4", "motion-preview-poster.png"):
        p = MOTION / name
        print(f"{name}: {p.stat().st_size / 1024:.0f} KB")


if __name__ == "__main__":
    main()
