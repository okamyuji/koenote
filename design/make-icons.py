#!/usr/bin/env python3
"""1つの図柄から、iOSのPNGとAndroidの適応アイコンを作る。

座標はAndroidの適応アイコンに合わせた108x108。iOSは、実際に見える中央の72x72を切り出す。
"""
import pathlib
import subprocess

ROOT = pathlib.Path(__file__).resolve().parent.parent
RES = ROOT / "androidApp/src/main/res"
IOS = ROOT / "iosApp/iosApp/Assets.xcassets/AppIcon.appiconset"

YELLOW, CORAL, TEAL, WHITE = "#FFC93C", "#FF6B5E", "#00A896", "#FFFFFF"
BACK_BUBBLE = "M37,29 H59 A10,10 0 0 1 69,39 V47 A10,10 0 0 1 59,57 H43 L33,65 V56.2 A10,10 0 0 1 27,47 V39 A10,10 0 0 1 37,29 Z"
FRONT_BUBBLE = "M51,43 H71 A11,11 0 0 1 82,54 V61 A11,11 0 0 1 75,71.2 V80 L65,72 H51 A11,11 0 0 1 40,61 V54 A11,11 0 0 1 51,43 Z"
BARS = [(48.5, 6), (54.75, 13), (61, 19), (67.25, 11), (73.5, 6)]
CENTER_Y, WIDTH = 57.5, 3.4
WAVE = " ".join(f"M{x},{CENTER_Y - h / 2} V{CENTER_Y + h / 2}" for x, h in BARS)

SVG = f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="18 18 72 72">
  <defs>
    <linearGradient id="bg" gradientUnits="userSpaceOnUse" x1="18" y1="18" x2="90" y2="90">
      <stop offset="0" stop-color="{YELLOW}"/>
      <stop offset="1" stop-color="{CORAL}"/>
    </linearGradient>
  </defs>
  <rect width="108" height="108" fill="url(#bg)"/>
  <path d="{BACK_BUBBLE}" fill="{TEAL}"/>
  <path d="{FRONT_BUBBLE}" fill="{WHITE}" stroke="url(#bg)" stroke-width="2.4"/>
  <path d="{WAVE}" fill="none" stroke="{CORAL}" stroke-width="{WIDTH}" stroke-linecap="round"/>
</svg>
"""


def vector(body, extra=""):
    return f"""<vector xmlns:android="http://schemas.android.com/apk/res/android"{extra}
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
{body}</vector>
"""


def fill(path, color, rule=""):
    return f'    <path android:pathData="{path}" android:fillColor="{color}"{rule}/>\n'


def wave(color):
    return (
        f'    <path android:pathData="{WAVE}" android:strokeColor="{color}"'
        f' android:strokeWidth="{WIDTH}" android:strokeLineCap="round"/>\n'
    )


BACKGROUND = f"""    <path android:pathData="M0,0 H108 V108 H0 Z">
        <aapt:attr name="android:fillColor">
            <gradient android:type="linear" android:startX="18" android:startY="18" android:endX="90" android:endY="90"
                android:startColor="{YELLOW}" android:endColor="{CORAL}"/>
        </aapt:attr>
    </path>
"""
FOREGROUND = (
    fill(BACK_BUBBLE, TEAL)
    + f'    <path android:pathData="{FRONT_BUBBLE}" android:fillColor="{WHITE}" android:strokeColor="#FF9B50" android:strokeWidth="2.4"/>\n'
    + wave(CORAL)
)
# 単色のアイコンは、端末が1色で塗る。手前の吹き出しだけを輪郭にして波形を見せる
MONOCHROME = (
    f'    <path android:pathData="{FRONT_BUBBLE}" android:strokeColor="#FFFFFF" android:strokeWidth="3.4"/>\n'
    + '    <path android:pathData="M37,29 H59 A10,10 0 0 1 68.5,38.5 H51 A15.5,15.5 0 0 0 35.5,54 V61 L33,65 V56.2 A10,10 0 0 1 27,47 V39 A10,10 0 0 1 37,29 Z" android:fillColor="#FFFFFF"/>\n'
    + wave("#FFFFFF")
)
ADAPTIVE = """<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background"/>
    <foreground android:drawable="@drawable/ic_launcher_foreground"/>
    <monochrome android:drawable="@drawable/ic_launcher_monochrome"/>
</adaptive-icon>
"""
CONTENTS = """{
  "images": [{ "filename": "AppIcon.png", "idiom": "universal", "platform": "ios", "size": "1024x1024" }],
  "info": { "author": "xcode", "version": 1 }
}
"""

svg = ROOT / "design/icon.svg"
svg.write_text(SVG)
aapt = ' xmlns:aapt="http://schemas.android.com/aapt"'
(RES / "drawable/ic_launcher_background.xml").write_text(vector(BACKGROUND, aapt))
(RES / "drawable/ic_launcher_foreground.xml").write_text(vector(FOREGROUND))
(RES / "drawable/ic_launcher_monochrome.xml").write_text(vector(MONOCHROME))
(RES / "mipmap-anydpi-v26/ic_launcher.xml").write_text(ADAPTIVE)
(IOS / "Contents.json").write_text(CONTENTS)
subprocess.run(["rsvg-convert", "-w", "1024", "-h", "1024", "-o", IOS / "AppIcon.png", svg], check=True)
