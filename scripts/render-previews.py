"""Render promotional layouts from unmodified app captures, using a local Chrome binary.

Usage: python scripts/render-previews.py --chrome /path/to/chrome
Only a temporary, isolated browser profile is used. No network content is loaded.
"""
import argparse
import base64
import html
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CARDS = [
    ("01-week", "一周课程，一眼看清", "轻扫切换周次，安排井井有条", "schedule"),
    ("02-create", "轻松安排每一课", "从空白格开始，拖拽选好节次", "editor"),
    ("03-weeks", "上课周次，自由选择", "单周、双周，或你选中的每一周", "weeks"),
    ("04-style", "你的课表，你来定义", "背景、配色与字体，随心调整", "appearance"),
    ("05-theme", "浅色深色，各有风格", "白天清晰，夜晚也舒适", "theme-dark"),
    ("06-local", "专注课程，少些打扰", "无广告 · 本地存储 · 核心功能离线可用", "schedule-dark"),
]

def data_image(path):
    return "data:image/png;base64," + base64.b64encode(path.read_bytes()).decode()

def render(chrome, profile, content, target, width, height):
    page = target.with_suffix(".html")
    page.write_text(content, encoding="utf-8")
    subprocess.run([chrome, "--headless", "--hide-scrollbars", "--disable-extensions",
                    "--no-first-run", "--force-device-scale-factor=1",
                    f"--user-data-dir={profile}", f"--window-size={width},{height}",
                    f"--screenshot={target}", "--virtual-time-budget=1200", page.as_uri()],
                   check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                   creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0), timeout=40)
    if not target.exists():
        raise RuntimeError("Chrome did not produce " + str(target))

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--chrome", required=True)
    args = parser.parse_args()
    output = ROOT / "docs/previews"
    output.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="itimetable-preview-") as profile:
        for name, title, subtitle, shot in CARDS:
            image = data_image(ROOT / "docs/screenshots" / (shot + ".png"))
            markup = f'''<!doctype html><meta charset="utf-8"><style>
*{{box-sizing:border-box}}body{{margin:0;width:1320px;height:2868px;background:white;font-family:"Microsoft YaHei","Noto Sans CJK SC",sans-serif;color:#08090c}}
.card{{position:absolute;inset:42px;border:2px solid #e8e8eb;border-radius:94px;overflow:hidden;background:#fff}}
h1{{position:absolute;top:168px;width:100%;margin:0;text-align:center;font-size:96px;font-weight:800;letter-spacing:-5px}}
p{{position:absolute;top:325px;width:100%;margin:0;text-align:center;font-size:40px;color:#3d4047;font-weight:400}}
.phone{{position:absolute;top:570px;left:96px;width:1040px;padding:16px;background:linear-gradient(120deg,#62646b,#17191d 12%,#020304 60%,#54565b);border-radius:104px;box-shadow:0 2px 0 2px #74767b,0 28px 70px #141b2918}}
.screen{{display:block;width:100%;border-radius:88px;background:#fafafa}}
.brand{{position:absolute;top:2550px;width:100%;text-align:center;color:#868b94;font-size:30px;letter-spacing:2px}}
</style><div class="card"><h1>{html.escape(title)}</h1><p>{html.escape(subtitle)}</p><div class="phone"><img class="screen" src="{image}"></div><div class="brand">iTimeTable · Android</div></div>'''
            render(args.chrome, profile, markup, output / (name + ".png"), 1320, 2868)
        thumbnails = "".join(f'<img src="{data_image(output / (name + ".png"))}">' for name, *_ in CARDS)
        render(args.chrome, profile, '<style>body{margin:0;padding:24px;background:#f0f1f5;display:grid;grid-template-columns:repeat(3,1fr);gap:18px}img{width:100%;border-radius:20px}</style>' + thumbnails, output / "overview.png", 1080, 1580)
        logo = data_image(ROOT / "docs/icon.png")
        shot = data_image(ROOT / "docs/screenshots/schedule.png")
        cover = f'''<meta charset="utf-8"><style>*{{box-sizing:border-box}}body{{margin:0;width:1280px;height:640px;background:#f7f8fc;font-family:"Microsoft YaHei",sans-serif;color:#121722;overflow:hidden}}.copy{{position:absolute;left:92px;top:98px}}.logo{{width:90px;border-radius:22px}}h1{{font-size:78px;margin:20px 0 14px;letter-spacing:-3px}}p{{font-size:27px;margin:10px 0;color:#535e74}}.preview{{position:absolute;left:858px;top:65px;width:330px;border:9px solid #252a34;border-radius:48px;box-shadow:0 24px 60px #24355720}}</style><div class="copy"><img class="logo" src="{logo}"><h1>iTimeTable</h1><p>轻一点的界面，清楚一点的每一天。</p><p style="font-size:22px;margin-top:32px">无广告 · 本地存储 · 核心功能离线可用</p></div><img class="preview" src="{shot}">'''
        render(args.chrome, profile, cover, ROOT / "docs/social-preview.png", 1280, 640)
    print("Rendered six previews, overview and repository cover.")

if __name__ == "__main__":
    main()
