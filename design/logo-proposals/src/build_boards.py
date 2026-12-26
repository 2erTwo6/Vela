#!/usr/bin/env python3
"""Compose and render the restrained second-round Vela logo boards."""

from __future__ import annotations

import html
import os
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
BOARDS = ROOT / "src" / "boards"
FONTCONFIG_FILE = ROOT / "tmp" / "fonts.conf"

ICON = "../../candidates/{id}/icon.png"
WORD_LIGHT = "../../candidates/{id}/wordmark-on-light.png"
WORD_DARK = "../../candidates/{id}/wordmark-on-dark.png"
BG = "../../layers/{id}-background.png"
FG = "../../layers/{id}-foreground.png"

ARROW = (
    '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" '
    'stroke-linecap="round" stroke-linejoin="round"><path d="M4 12h15M13 6l6 6-6 6"/></svg>'
)

ITEMS = [
    {
        "id": "05-paper",
        "no": "05",
        "theme": "t-paper",
        "cn": "纸帆",
        "en": "PAPER",
        "line": "暖纸色上，两笔折线收成一枚 V。没有光效，只有纸与墨。",
        "desc": "把双帆收成两笔利落的折线。底色是带纸张温度的暖白，V 只用墨色和一个稍浅的折面；没有渐变、光效和多余图形，只剩下形与留白。",
        "motion": "纸底轻移 · 墨帆微浮",
        "motion_detail": "背景层的纸底与圆缓缓呼吸、轻移；前景墨帆上浮约 4px、轻转 0.8°。",
        "safe_note": "实心前景位于 66dp 安全圆内（307.2 / 312.9px）。",
        "overview_swatches": ["#12213A", "#2C405C", "#EEE8DD"],
        "colors": [("#12213A", "墨蓝"), ("#2C405C", "折面"), ("#EEE8DD", "纸白"), ("#EAE4D8", "圆影")],
    },
    {
        "id": "06-cobalt",
        "no": "06",
        "theme": "t-cobalt",
        "cn": "蓝帆",
        "en": "COBALT",
        "line": "只剩钴蓝与白。两片弧形帆合成 V，右帆略淡。",
        "desc": "把颜色收回到蓝与白。两片弧形帆共用一个底点，外缘向上扬起，合成一个轻盈的 V；右帆略淡的冰白，是画面里唯一的第二种颜色。",
        "motion": "蓝底轻移 · 双帆微浮",
        "motion_detail": "背景蓝色缓慢流动；前景双帆上浮约 4px、轻转 0.9°。",
        "safe_note": "实心前景位于 66dp 安全圆内（283.0 / 312.9px）。",
        "overview_swatches": ["#1953F2", "#EAF1FF", "#FFFFFF"],
        "colors": [("#1953F2", "钴蓝"), ("#2B69FF", "亮蓝"), ("#EAF1FF", "冰白"), ("#FFFFFF", "纯白")],
    },
    {
        "id": "07-moon",
        "no": "07",
        "theme": "t-moon",
        "cn": "墨月",
        "en": "MOON",
        "line": "墨色底上，一枚米白月牙被 V 形留白切开。只此两色。",
        "desc": "在墨色上只放一枚米白月牙。V 形留白从圆的上方切下去，既是 Vela 的 V，也是月相被切开的缺口；没有第二种装饰色，也没有光晕和阴影。",
        "motion": "夜色轻移 · 月牙微转",
        "motion_detail": "背景墨色极轻地明暗与位移；前景月牙左右轻转约 3°、上浮约 3px。",
        "safe_note": "实心前景位于 66dp 安全圆内（235.6 / 312.9px）。",
        "overview_swatches": ["#0F1419", "#F4EFE4"],
        "colors": [("#0F1419", "墨色"), ("#F4EFE4", "月白")],
    },
]


def swatches_hex(colors, css_class):
    return '<div class="' + css_class + '">' + "".join(
        f'<span class="sw"><i style="background:{c}"></i><small>{c}</small></span>' for c in colors
    ) + "</div>"


def swatches_named(colors):
    return '<div class="colors">' + "".join(
        f'<span class="sw named"><i style="background:{c}"></i><b>{html.escape(name)}</b><small>{c}</small></span>'
        for c, name in colors
    ) + "</div>"


def topbar(right: str) -> str:
    return f"""
  <header class="topbar">
    <div class="brandline"><span>VELA</span><span class="sep">/</span><span class="sub">SIMPLE LOGO SET</span></div>
    <div class="topmeta">{html.escape(right)}</div>
  </header>"""


def overview():
    cards = []
    for c in ITEMS:
        cards.append(
            f"""
    <article class="choice {c['theme']}">
      <div class="icon-box"><img src="{ICON.format(id=c['id'])}" alt="{c['cn']}图标"></div>
      <div class="name-row"><span class="no">{c['no']}</span><h2>{c['cn']}</h2><span class="en">{c['en']}</span></div>
      <p class="line">{html.escape(c['line'])}</p>
      <div class="wm-row"><img src="{WORD_LIGHT.format(id=c['id'])}" alt="vela"></div>
      <div class="meta-row">{swatches_hex(c['overview_swatches'], 'swatches')}<span class="motion-label">{c['motion']}</span></div>
    </article>"""
        )
    doc = f"""<!doctype html>
<html lang="zh-CN">
<head><meta charset="utf-8"><title>Vela · 简洁 Logo 方向</title><link rel="stylesheet" href="style.css"></head>
<body>
<div class="board">
  {topbar('3 DIRECTIONS · 05—07')}
  <section class="intro">
    <h1>更简洁的三个方向。</h1>
    <p>去掉渐变光效、太阳、星轨和多余装饰，只保留基本形、单色和留白。三套图标仍然拆成背景层与前景层，动效也相应收敛。</p>
  </section>
  <section class="choices">{''.join(cards)}
  </section>
  <footer class="foot">
    <span><b>回复编号即可</b>（05 / 06 / 07）；也可以只定图标，字标和配色之后再说。</span>
    <span class="right">本轮仅为提案 · 未改动应用资源</span>
  </footer>
</div>
</body>
</html>
"""
    (BOARDS / "00-overview.html").write_text(doc, encoding="utf-8")


def detail(c):
    cid = c["id"]
    sizes = [(96, 96), (68, 68), (48, 48), (34, 34), (24, 24)]
    sizes_html = "".join(
        f'<div class="size-item"><img src="{ICON.format(id=cid)}" style="width:{shown}px;height:{shown}px" alt=""><span>{px}</span></div>'
        for px, shown in sizes
    )
    doc = f"""<!doctype html>
<html lang="zh-CN">
<head><meta charset="utf-8"><title>Vela · {c['no']} {c['cn']} {c['en']}</title><link rel="stylesheet" href="style.css"></head>
<body>
<div class="board detail {c['theme']}">
  {topbar(f"SIMPLE SET · {c['no']}")}
  <section class="hero">
    <div class="hero-icon"><img src="{ICON.format(id=cid)}" alt="{c['cn']}图标"></div>
    <div class="hero-copy">
      <div class="kicker">{c['no']} · {c['en']}</div>
      <h1><span>{c['cn']}</span><span class="en">{c['en']}</span></h1>
      <p class="hero-desc">{html.escape(c['desc'])}</p>
      <div class="brand-row">
        <img class="wm" src="{WORD_LIGHT.format(id=cid)}" alt="vela">
        {swatches_named(c['colors'])}
      </div>
    </div>
  </section>
  <div class="rule"></div>
  <section class="lower">
    <div class="panel">
      <h3>双层结构</h3>
      <p class="pnote">背景层与透明前景层分开导出，共用同一条圆角轮廓裁切。</p>
      <div class="tiles">
        <div class="tile-unit"><div class="tile"><img src="{BG.format(id=cid)}" alt="背景层"></div><div class="tcap">背景层</div></div>
        <div class="tile-arrow">{ARROW}</div>
        <div class="tile-unit"><div class="tile foreground"><img src="{FG.format(id=cid)}" alt="前景层"></div><div class="tcap">前景层</div></div>
        <div class="tile-arrow">{ARROW}</div>
        <div class="tile-unit"><div class="tile"><img src="{ICON.format(id=cid)}" alt="合成图标"></div><div class="tcap">合成图标</div></div>
      </div>
      <div class="motion-line"><span class="dot"></span><span><b>建议动效</b>　{c['motion_detail']} {c['safe_note']}</span></div>
    </div>
    <div class="panel">
      <h3>字标</h3>
      <p class="pnote">三套统一使用 Sora SemiBold 小写字标，不加标点与装饰。</p>
      <div class="wm-samples">
        <div class="wm-sample light"><img src="{WORD_LIGHT.format(id=cid)}" alt="vela 浅底字标"></div>
        <div class="wm-sample dark"><img src="{WORD_DARK.format(id=cid)}" alt="vela 深底字标"></div>
      </div>
      <div class="wm-cap-row"><span>浅底</span><span>深底</span></div>
      <div class="wm-extra">可单独用于欢迎页、关于页与启动画面；也可以只使用图标。</div>
    </div>
    <div class="panel">
      <h3>实际尺度</h3>
      <p class="pnote">缩到桌面图标大小，仍然看得清它的基本形。</p>
      <div class="sizes-box">{sizes_html}</div>
      <div class="size-note">左起：96 / 68 / 48 / 34 / 24 px。<br>手机桌面常见 48px；确认后我再补全单色主题图标与系统各形状裁切。</div>
    </div>
  </section>
  <footer class="foot">
    <span>确认编号后，再替换应用图标、主页 Logo 与欢迎页。</span>
    <span class="right">本轮仅为提案 · 未改动应用资源</span>
  </footer>
</div>
</body>
</html>
"""
    (BOARDS / f"{c['no']}-{c['id'].split('-', 1)[1]}.html").write_text(doc, encoding="utf-8")


def render_html(page, out, w=1800, h=1000):
    env = os.environ.copy()
    env["HOME"] = str(ROOT / "tmp" / "ffhome")
    env["XDG_CACHE_HOME"] = str(ROOT / "tmp" / "ffcache")
    env["XDG_CONFIG_HOME"] = str(ROOT / "tmp" / "ffconfig")
    env["MOZ_HEADLESS"] = "1"
    env["MOZ_DISABLE_CONTENT_SANDBOX"] = "1"
    for key in ("HOME", "XDG_CACHE_HOME", "XDG_CONFIG_HOME"):
        Path(env[key]).mkdir(parents=True, exist_ok=True)
    profile = ROOT / "tmp" / "ffprofile"
    profile.mkdir(parents=True, exist_ok=True)
    cmd = [
        "firefox", "--headless", "--no-remote", "--profile", str(profile),
        f"--window-size={w},{h}", "--screenshot", str(out), (BOARDS / page).as_uri(),
    ]
    result = subprocess.run(cmd, env=env, capture_output=True, text=True, timeout=90)
    if result.returncode != 0:
        sys.stderr.write(result.stdout[-1200:] + "\n" + result.stderr[-1200:] + "\n")
        raise SystemExit(f"Firefox failed on {page}")


def build():
    BOARDS.mkdir(parents=True, exist_ok=True)
    # Make sure the fontconfig is present before Firefox is launched.
    sys.path.insert(0, str(ROOT / "src"))
    from build_assets import fontconfig_file
    fontconfig_file()
    overview()
    for c in ITEMS:
        detail(c)


def render():
    render_html("00-overview.html", ROOT / "00-overview.png")
    for c in ITEMS:
        render_html(f"{c['no']}-{c['id'].split('-', 1)[1]}.html", ROOT / f"{c['no']}-{c['id'].split('-', 1)[1]}.png")
    print("Rendered simple overview and 3 detail boards.")


if __name__ == "__main__":
    build()
    render()
