# Vela · Logo 提案（简洁版）

上一版渐变、光晕、太阳与星轨的方向已撤下。这一轮只保留 **三套更克制的方案**：基本形、单色或双色、留白；没有光效、星点、阴影或多余装饰。三套都仍是 **背景层 + 透明前景层** 的双层图标，只是动效更轻。

> 当前阶段只做提案，**应用本体与现有图标资源均未改动**。

![三套简洁方案总览](./00-overview.png)

## 三个方向

| 编号 | 方案 | 描述 |
|---|---|---|
| **05** | **纸帆 PAPER** | 暖纸白底上，两笔墨色折线收成一枚 V；只多一个稍浅的折面，底下一枚同色系纸圆。最安静、偏文具与纸张质感。 |
| **06** | **蓝帆 COBALT** | 只有钴蓝与白。两片弧形帆共用一个底点合成 V，右帆略淡一点冰白，留下风向。最干净，也最接近现代浏览器的主色。 |
| **07** | **墨月 MOON** | 墨黑底上只有一轮米白月牙，V 形留白从圆的上方切下去。最抽象、最有夜间气质，只有两种颜色。 |

字标三套统一：**Sora SemiBold 小写 `vela`**，紧字距，无标点、无彩色圆点、无额外图形；配浅底与深底两版。

## 单方案展板

- [05 · 纸帆 PAPER](./05-paper.png)
- [06 · 蓝帆 COBALT](./06-cobalt.png)
- [07 · 墨月 MOON](./07-moon.png)

每张展板只保留三类信息：大图标与配色、背景/前景拆分、字标与 96—24px 实际尺度。

## 分层动效

![轻动效预览](./motion/motion-preview-poster.png)

- [motion/motion-preview.gif](./motion/motion-preview.gif)（1200 × 480，10 fps，3 秒循环）
- [motion/motion-preview.mp4](./motion/motion-preview.mp4)（1500 × 600，20 fps，3 秒循环）

动效只做很小幅度的两层独立位移，不做发光、闪星或颜色脉冲：

| 方案 | 背景层 | 前景层 |
|---|---|---|
| 05 纸帆 | 纸底与圆缓慢轻移、呼吸 | 墨帆上浮约 4px、轻转 0.8° |
| 06 蓝帆 | 蓝底轻移 | 双帆上浮约 4px、轻转 0.9° |
| 07 墨月 | 墨底极轻位移 | 月牙左右微转约 3°、上浮约 3px |

实际桌面启动器是否支持分层动效、支持到什么程度，由设备系统与启动器决定；分层素材本身已全部备好。

## 双层图标规格

- `layers/<id>-background.png`：1024 × 1024，全幅不透明背景层。
- `layers/<id>-foreground.png`：1024 × 1024，透明底前景层。
- `candidates/<id>/icon.svg` / `icon.png`：带圆角（232/1024）的合成图标。
- `candidates/<id>/wordmark-on-light.*` / `wordmark-on-dark.*`：已转曲的字标。

Android 自适应图标 66dp 安全圆（按 1024 工作尺寸折算，半径 312.9px）检查：

| 方案 | 前景实心主体最远半径 | 结果 |
|---|---|---|
| 05 纸帆 | 307.2px | 通过 |
| 06 蓝帆 | 283.0px | 通过 |
| 07 墨月 | 235.6px | 通过 |

## 目录

```text
design/logo-proposals/
├── 00-overview.png          三方向总览
├── 05-paper.png             05 细节
├── 06-cobalt.png            06 细节
├── 07-moon.png              07 细节
├── candidates/<id>/         icon + 浅/深底字标（SVG、PNG）
├── layers/<id>-background.* 背景层
├── layers/<id>-foreground.* 前景层
├── exports/                 512px 图标、旧图标参考
├── motion/                  GIF / MP4 / 封面
├── fonts/installed/         Sora、Manrope 字体与 OFL 授权（仅供预览渲染）
└── src/                     资源、字标、展板与动效生成脚本
```

## 重新渲染

```bash
cd design/logo-proposals
python3 src/build_assets.py

# 字标已转曲；只在改字标时重跑，需要 fontkit
mkdir -p tmp && npm install --prefix tmp fontkit
NODE_PATH="$PWD/tmp/node_modules" node src/build_wordmarks.cjs

python3 src/build_boards.py     # 需要 Firefox 无头渲染
python3 src/build_motion.py     # 需要 rsvg-convert、ffmpeg
```

字体（Sora、Manrope）为 SIL OFL 1.1；中文字使用系统 Noto Sans CJK SC。`tmp/` 是渲染临时目录，可随时删除。

## 选定之后

回复编号即可（如「07」）。确认后再把所选方案转换为 Android 自适应图标的 `background` / `foreground` / `monochrome`，替换主页 Logo、欢迎页图标与启动器图标，重新构建 APK。
