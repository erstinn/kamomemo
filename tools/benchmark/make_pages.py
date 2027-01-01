#!/usr/bin/env python3
"""Makes the pictures of the OCR benchmark, and the text that is really on them.

    python3 tools/benchmark/make_pages.py test benchmark/test
    python3 tools/benchmark/make_pages.py dev /tmp/dev

Chromium sets the pages, because it knows how to print vertical Japanese with furigana. The pages that
stand for photographs are then bent, tilted, badly lit, blurred and made noisy. This is a controlled
imitation of a photograph, not a photograph; real pictures come from fetch_real.py.

Needs: pip install playwright opencv-python-headless numpy pillow
"""
import hashlib
import json
import os
import re
import sys
import urllib.parse
import urllib.request
from concurrent.futures import ProcessPoolExecutor
from multiprocessing import get_context
from pathlib import Path

import cv2
import numpy as np
from playwright.sync_api import sync_playwright

from texts import TEXTS

FONTS = {
    # Free fonts from Google Fonts.
    "mincho": "ofl/shipporimincho/ShipporiMincho-Regular.ttf",
    "mincho2": "ofl/zenoldmincho/ZenOldMincho-Regular.ttf",
    "bizmincho": "ofl/bizudpmincho/BIZUDPMincho-Regular.ttf",
    "gothic": "ofl/zenkakugothicnew/ZenKakuGothicNew-Regular.ttf",
    "bold": "ofl/zenkakugothicnew/ZenKakuGothicNew-Bold.ttf",
    "bizgothic": "ofl/bizudpgothic/BIZUDPGothic-Regular.ttf",
    "antique": "ofl/zenantique/ZenAntique-Regular.ttf",
    "klee": "ofl/kleeone/KleeOne-Regular.ttf",
    "notoserif": "ofl/notoserifjp/NotoSerifJP[wght].ttf",
    "notosans": "ofl/notosansjp/NotoSansJP[wght].ttf",
    "kaisei": "ofl/kaiseiopti/KaiseiOpti-Regular.ttf",
    "rounded": "ofl/mplusrounded1c/MPLUSRounded1c-Regular.ttf",
    "kiwi": "ofl/kiwimaru/KiwiMaru-Regular.ttf",
}
FONT_SOURCE = "https://raw.githubusercontent.com/google/fonts/main/"

# The sets do not share fonts for the body text either.
STYLE = {
    "test": dict(serif="mincho", serif2="bizmincho", sans="gothic", sans2="bizgothic", hand="klee", seed=1),
    "dev": dict(serif="mincho2", serif2="mincho", sans="bizgothic", sans2="gothic", hand="klee", seed=2),
    "unseen": dict(serif="notoserif", serif2="kaisei", sans="notosans", sans2="rounded", hand="kiwi", seed=3),
}

RUBY = re.compile(r"(?:｜([^《]+)|([一-龯々]+))《([^》]+)》")


def ruby(text):
    return RUBY.sub(lambda m: f"<ruby>{m[1] or m[2]}<rt>{m[3]}</rt></ruby>", text)


def plain(text):
    return RUBY.sub(lambda m: m[1] or m[2], text).strip("　 ")


def paragraphs(texts, indent=False):
    return "".join(f"<p>{ruby(t.lstrip('　'))}</p>" if not t.startswith("　") else f"<p>　{ruby(t[1:])}</p>" for t in texts)


def join(*parts):
    lines = []
    for part in parts:
        lines += [plain(t) for t in ([part] if isinstance(part, str) else part)]
    return "\n".join(lines)


def pages(t, s):
    """name, category, direction, width, height, css, html, text, what to do to it."""
    vertical = "writing-mode:vertical-rl;"
    page = "p{margin:0}"

    # --- Clean print -------------------------------------------------------------------------------
    yield ("h-notice", "horizontal", "h", 1100, 640, f"{page}body{{font:34px/1.8 {s['sans']};padding:60px 70px}}", paragraphs(t["notice"]), join(t["notice"]), {})
    yield ("h-article", "horizontal", "h", 1000, 900, f"{page}body{{font:30px/1.9 {s['serif']};padding:60px}}p{{text-indent:1em}}", paragraphs(t["article"]), join(t["article"]), {})
    yield ("h-columns", "horizontal", "h", 1300, 700, f"{page}body{{font:26px/1.8 {s['sans2']};padding:50px;display:flex;gap:70px}}div{{flex:1}}",
           "".join(f"<div>{paragraphs(c)}</div>" for c in t["columns"]), join(*t["columns"]), {})

    for i, text in enumerate(t["short_v"]):
        size = 56 - i * 8
        yield (f"v-single-{i + 1}", "vertical-single", "v", 260, 140 + size * len(text[0]) + 60, f"{page}body{{{vertical}font:{size}px/1.6 {[s['serif'], s['sans'], s['serif2']][i]};padding:70px 80px}}",
               paragraphs(text), join(text), {})

    yield ("v-multi-notice", "vertical-multi", "v", 900, 900, f"{page}body{{{vertical}font:36px/1.8 {s['sans']};padding:70px}}", paragraphs(t["notice"]), join(t["notice"]), {})
    yield ("v-multi-article", "vertical-multi", "v", 1100, 860, f"{page}body{{{vertical}font:30px/1.8 {s['serif']};padding:60px}}", paragraphs(["　" + p for p in t["article"]]), join(t["article"]), {})
    yield ("v-multi-dialogue", "vertical-multi", "v", 900, 1000, f"{page}body{{{vertical}font:32px/1.9 {s['serif2']};padding:70px}}", paragraphs(t["dialogue"]), join(t["dialogue"]), {})

    # --- Mixed directions --------------------------------------------------------------------------
    mixed = (f"<h1>{t['mixed_side']}</h1><div class=v>{paragraphs(['　' + p for p in t['mixed']])}</div><div class=box></div><div class=c>{t['mixed_caption']}</div>")
    yield ("mixed-magazine", "mixed", "m", 1000, 1100,
           f"{page}body{{padding:60px;font:32px/1.8 {s['serif']}}}h1{{font:44px/1.4 {'bold'};margin:0 0 40px}}.v{{{vertical}height:520px;margin-left:auto}}"
           f".box{{margin-top:50px;width:520px;height:170px;background:linear-gradient(120deg,#999,#445)}}.c{{font:22px/1.6 {s['sans']};margin-top:10px}}",
           mixed, join(t["mixed_side"], t["mixed"], t["mixed_caption"]), {})
    poster = f"<div class=v>{'<br>'.join(t['sign'])}</div><div class=h>{'<br>'.join(t['mixed_h'])}</div>"
    yield ("mixed-poster", "mixed", "m", 1000, 1000,
           f"body{{padding:60px;background:#fdf6d8}}.v{{{vertical}font:72px/1.5 bold;height:560px;margin:0 60px 60px auto;color:#a01818}}.h{{font:30px/1.8 {s['sans']};color:#223}}",
           poster, join(t["sign"], t["mixed_h"]), {})

    # --- Furigana and small print ------------------------------------------------------------------
    yield ("ruby-horizontal", "furigana", "h", 1100, 480, f"{page}body{{font:40px/2.1 {s['hand']};padding:50px 60px}}rt{{font-size:.45em}}", paragraphs(t["ruby_h"]), join(t["ruby_h"]), {})
    yield ("ruby-vertical", "furigana", "v", 800, 900, f"{page}body{{{vertical}font:40px/2.1 {s['hand']};padding:60px}}rt{{font-size:.45em}}", paragraphs(t["ruby_h"]), join(t["ruby_h"]), {})
    yield ("small-print", "furigana", "h", 1500, 420, f"{page}body{{font:17px/1.6 {s['sans']};padding:40px 50px}}", paragraphs(t["small"]), join(t["small"]), {})

    # --- Manga -------------------------------------------------------------------------------------
    for name, bubbles in (("manga-1", t["manga"]), ("manga-2", t["manga_b"])):
        # Right to left, top to bottom: the way the panels are read.
        spots = [(560, 50, 0), (90, 90, 1), (620, 560, 2), (330, 620, 3), (60, 560, 4)][: len(bubbles)]
        frames = [(480, 20, 500, 460), (20, 20, 440, 460), (20, 500, 960, 480)]
        html = "".join(f'<div class=f style="left:{x}px;top:{y}px;width:{w}px;height:{h}px"></div>' for x, y, w, h in frames)
        for (x, y, k), lines in zip(spots, bubbles):
            html += f'<div class=b style="left:{x}px;top:{y}px"><div>{"<br>".join(ruby(line) for line in lines)}</div></div>'
        css = (f"body{{position:relative}}.f{{position:absolute;border:5px solid #111;box-sizing:border-box;background:"
               f"repeating-linear-gradient(45deg,#bbb 0 2px,#fff 2px 9px),radial-gradient(#777 25%,#ddd 26%)}}"
               f".b{{position:absolute;background:#fff;border:3px solid #111;border-radius:50%;padding:52px 46px}}.b div{{{vertical}font:34px/1.45 antique;}}rt{{font-size:.42em}}")
        yield (name, "manga", "v", 1000, 1000, css, html, join(*[["".join(plain(line) for line in b)] for b in bubbles]), {"jpeg": 70})

    # --- Novels ------------------------------------------------------------------------------------
    novel = f"{page}body{{{vertical}font:27px/1.75 {s['serif']};padding:70px 60px;background:#f6f0e0;color:#1c1a18}}rt{{font-size:.45em}}"
    yield ("novel-photo", "novel", "v", 860, 1180, novel, paragraphs(t["novel_a"]), join(t["novel_a"]), {"photo": dict(bend=.05, tilt=1.2, noise=4, blur=.7)})
    yield ("novel-ruby-photo", "novel", "v", 860, 1180, novel.replace("27px/1.75", "29px/2.0"), paragraphs(t["novel_b"]), join(t["novel_b"]), {"photo": dict(bend=.03, tilt=-1.5, noise=4, blur=.7, shadow=.35)})
    decks = f"<div>{paragraphs(t['dialogue'])}</div><div>{paragraphs(t['novel_a'][:2])}</div>"
    yield ("novel-two-decks", "novel", "v", 1000, 1300, f"{page}body{{padding:60px;background:#f8f4ea}}div{{{vertical}height:540px;width:880px;font:28px/1.8 {s['serif2']};margin-bottom:60px}}",
           decks, join(t["dialogue"], t["novel_a"][:2]), {})

    # --- Textbook ----------------------------------------------------------------------------------
    book = (f"<h1>{t['textbook_title']}</h1>{paragraphs(t['textbook'])}<div class=b><b>{t['textbook_box'][0]}</b><br>{t['textbook_box'][1]}</div>"
            + "".join(f"<p class=l>{x}</p>" for x in t["textbook_list"]))
    css = f"{page}body{{font:29px/1.8 {s['sans']};padding:60px 70px}}h1{{font:46px/1.4 bold;margin:0 0 24px}}.b{{border:3px solid #269;border-radius:14px;padding:16px 26px;margin:28px 0;background:#eaf4fb}}b{{font-family:bold}}"
    text = join(t["textbook_title"], t["textbook"], t["textbook_box"], t["textbook_list"])
    yield ("textbook", "textbook", "h", 1000, 1000, css, book, text, {})
    yield ("textbook-photo", "textbook", "h", 1000, 1000, css, book, text, {"photo": dict(bend=.04, tilt=2, noise=5, blur=.8, shadow=.4)})
    side = f"<h1>{t['textbook_title']}</h1><div class=v>{paragraphs(['　' + p for p in t['textbook']])}</div>"
    yield ("textbook-vertical", "textbook", "v", 900, 900, f"{page}body{{{vertical}padding:60px;font:32px/1.9 {s['serif2']}}}h1{{font:48px/1.5 bold;margin:0 0 0 30px}}", side, join(t["textbook_title"], t["textbook"]), {})

    # --- Difficult light and angles ----------------------------------------------------------------
    body = f"{page}body{{font:34px/1.8 {s['sans']};padding:70px;background:#fbfaf6}}"
    upright = f"{page}body{{{vertical}font:34px/1.8 {s['serif']};padding:70px;background:#f7f2e6}}"
    yield ("dark-horizontal", "low-light", "h", 1100, 640, body, paragraphs(t["notice"]), join(t["notice"]), {"photo": dict(light=.22, noise=16, blur=1.1, tilt=1)})
    yield ("dark-vertical", "low-light", "v", 900, 900, upright, paragraphs(t["article"][:2]), join(t["article"][:2]), {"photo": dict(light=.25, noise=14, blur=1.0, tilt=-1, shadow=.5)})
    yield ("shadow-horizontal", "low-light", "h", 1000, 900, body.replace("34px", "30px"), paragraphs(t["article"]), join(t["article"]), {"photo": dict(light=.7, noise=6, blur=.8, shadow=.75)})
    yield ("tilt-horizontal", "perspective", "h", 1100, 640, body, paragraphs(t["notice"]), join(t["notice"]), {"photo": dict(tilt=8, noise=4, blur=.7)})
    yield ("tilt-vertical", "perspective", "v", 900, 900, upright, paragraphs(t["notice"]), join(t["notice"]), {"photo": dict(tilt=-7, noise=4, blur=.7)})
    yield ("angle-horizontal", "perspective", "h", 1000, 900, body.replace("34px", "30px"), paragraphs(t["article"]), join(t["article"]), {"photo": dict(angle=.20, tilt=3, noise=4, blur=.7)})
    yield ("angle-vertical", "perspective", "v", 900, 900, upright, paragraphs(t["dialogue"]), join(t["dialogue"]), {"photo": dict(angle=.18, tilt=-3, noise=4, blur=.7)})

    # --- Screens -----------------------------------------------------------------------------------
    yield ("screen-settings", "screenshot", "h", 1080, 1200, f"body{{font:42px/1.3 {s['sans']};background:#fff}}div{{padding:44px 60px;border-bottom:2px solid #ddd}}div:first-child{{font:60px bold}}",
           "".join(f"<div>{x}</div>" for x in t["settings"]), join(t["settings"]), {"png": 1})
    chat = "".join(f'<div class="{"me" if me else "you"}"><span>{x}</span></div>' for x, me in t["chat"])
    yield ("screen-chat", "screenshot", "h", 1080, 1300, f"body{{font:42px/1.45 {s['sans']};background:#7a93b8;padding:40px}}div{{margin:34px 0;display:flex}}span{{padding:22px 32px;border-radius:32px;max-width:680px;background:#fff}}.me{{justify-content:flex-end}}.me span{{background:#8de055}}",
           chat, join([x.replace("☔", "") for x, _ in t["chat"]]), {"png": 1})
    yield ("screen-dark", "screenshot", "h", 1080, 1100, f"{page}body{{font:40px/1.7 {s['sans2']};background:#15181c;color:#dfe3e8;padding:50px}}h1{{font:56px/1.4 bold;margin:0 0 30px;color:#fff}}p{{margin-bottom:24px}}",
           f"<h1>{t['web_title']}</h1>{paragraphs(t['web'])}", join(t["web_title"], t["web"]), {"png": 1})

    # --- Characters that look alike ----------------------------------------------------------------
    yield ("alike-horizontal", "look-alike", "h", 1000, 560, f"body{{font:34px/2.2 {s['sans']};padding:50px 60px}}", "".join(f"<div>{x}</div>" for x in t["lookalike"]), join(t["lookalike"]), {})
    yield ("alike-vertical", "look-alike", "v", 640, 1000, f"body{{{vertical}font:34px/2.6 {s['serif']};padding:60px 50px}}", "".join(f"<div>{x}</div>" for x in t["lookalike"]), join(t["lookalike"]), {})

    # --- Large photographs of small print. A4 at arm's length ----------------------------------------
    contract = f"{page}body{{font:18px/1.75 {s['serif']};padding:80px 90px;background:#fdfdfb}}p{{margin-bottom:12px}}"
    yield ("large-12mp", "high-resolution", "h", 1240, 930, contract, paragraphs(t["hires"]), join(t["hires"]), {"photo": dict(size=(4032, 3024), tilt=1, noise=5, blur=1.4, shadow=.2), "jpeg": 80})
    yield ("large-12mp-vertical", "high-resolution", "v", 1240, 930, contract.replace("body{", "body{" + vertical), paragraphs(t["hires"]), join(t["hires"]), {"photo": dict(size=(4032, 3024), tilt=-1, noise=5, blur=1.4), "jpeg": 80})
    yield ("large-48mp", "high-resolution", "h", 2000, 1500, contract.replace("18px/1.75", "17px/1.7").replace("80px 90px", "300px 520px 300px 560px"), paragraphs(t["hires"]), join(t["hires"]),
           {"photo": dict(size=(8064, 6048), tilt=.6, noise=3, blur=2.2), "jpeg": 72})


def photograph(page, rng, size=None, tilt=0.0, angle=0.0, bend=0.0, light=1.0, noise=0.0, blur=0.0, shadow=0.0):
    """Lays [page] on a table and takes a picture of it. 0..255, BGR."""
    h, w = page.shape[:2]
    if size:
        width, height = size
    else:
        width, height = int(w * 1.3), int(h * 1.25)
    scale = min(width * .92 / w, height * .92 / h)

    # The curve of an open book: columns of pixels move down along half a sine.
    if bend:
        x = np.linspace(0, np.pi / 2, w)
        shift = (np.sin(x) * bend * h).astype(np.float32)
        lift = int(np.ceil(shift.max())) + 1
        taller = cv2.copyMakeBorder(page, 0, lift, 0, 0, cv2.BORDER_REPLICATE)
        ys, xs = np.mgrid[0 : h + lift, 0:w].astype(np.float32)
        page = cv2.remap(taller, xs, ys - shift[None, :], cv2.INTER_CUBIC, borderMode=cv2.BORDER_REPLICATE)
        h, w = page.shape[:2]
        scale = min(width * .92 / w, height * .92 / h)

    corners = np.float32([[0, 0], [w, 0], [w, h], [0, h]])
    centred = (corners - [w / 2, h / 2]) * scale
    # Further away at the top, as for a phone that is not held flat above the page.
    squeeze = 1 - angle * (h / 2 - corners[:, 1]) / h
    centred *= squeeze[:, None]
    a = np.deg2rad(tilt)
    turned = centred @ np.array([[np.cos(a), np.sin(a)], [-np.sin(a), np.cos(a)]])
    span = np.abs(turned).max(axis=0)
    turned *= min(1, width * .49 / span[0], height * .49 / span[1])
    target = np.float32(turned + [width / 2, height / 2])
    matrix = cv2.getPerspectiveTransform(corners, target)

    grain = cv2.resize(rng.normal(0, 1, (height // 40 + 1, width // 6 + 1)).astype(np.float32), (width, height), interpolation=cv2.INTER_CUBIC)
    table = np.clip(np.float32([70, 96, 128])[None, None] + grain[..., None] * 9, 0, 255)
    flat = cv2.warpPerspective(page, matrix, (width, height), flags=cv2.INTER_AREA if scale < 1 else cv2.INTER_CUBIC)
    mask = cv2.warpPerspective(np.full((h, w), 255, np.uint8), matrix, (width, height))[..., None] / np.float32(255)
    picture = flat * mask + table * (1 - mask)

    y, x = np.mgrid[0:height, 0:width].astype(np.float32)
    falloff = 1 - .22 * ((x / width - .35) ** 2 + (y / height - .3) ** 2) * 2
    if shadow:
        # A soft hand or phone between the lamp and the page.
        edge = (x / width * 1.1 + y / height * .8) - 1.05
        falloff *= 1 - shadow * (1 / (1 + np.exp(-edge * 14)))
    picture = picture * falloff[..., None] * light
    if light < .5:
        picture *= np.float32([.72, .9, 1.0])
    if blur:
        picture = cv2.GaussianBlur(picture, (0, 0), blur)
    if noise:
        picture = picture + rng.normal(0, noise * .75, picture.shape) + rng.normal(0, noise * .5, picture.shape[:2])[..., None]
    return np.clip(picture, 0, 255).astype(np.uint8)


def fonts(folder):
    folder.mkdir(parents=True, exist_ok=True)
    rules = []
    for name, path in FONTS.items():
        file = folder / Path(path).name
        if not file.exists():
            with urllib.request.urlopen(FONT_SOURCE + urllib.parse.quote(path)) as response:
                file.write_bytes(response.read())
        rules.append(f"@font-face{{font-family:{name};src:url('{file.resolve().as_uri()}')}}")
    return "".join(rules)


def finish(png, seed, effects, file):
    """Turns the page from the browser into the picture to read, and returns its line for the log and its hash."""
    picture = cv2.imdecode(np.frombuffer(png, np.uint8), cv2.IMREAD_COLOR)
    if "photo" in effects:
        picture = photograph(picture, np.random.default_rng(seed), **effects["photo"])
    options = [cv2.IMWRITE_PNG_COMPRESSION, 9] if file.suffix == ".png" else [cv2.IMWRITE_JPEG_QUALITY, effects.get("jpeg", 85)]
    cv2.imwrite(str(file), picture, options)
    data = file.read_bytes()
    print(f"{file.name:28} {picture.shape[1]}x{picture.shape[0]} {len(data) // 1024} kB", flush=True)
    return hashlib.sha256(data).hexdigest()


def main():
    which, output = sys.argv[1], Path(sys.argv[2])
    only = sys.argv[3] if len(sys.argv) > 3 else ""
    output.mkdir(parents=True, exist_ok=True)
    style = STYLE[which]
    faces = fonts(Path(__file__).parent / "fonts")
    truth = []
    with ProcessPoolExecutor(mp_context=get_context("spawn")) as pool, sync_playwright() as p:
        # CHROMIUM names a browser that is installed already.
        browser = p.chromium.launch(executable_path=os.environ.get("CHROMIUM"))
        for i, (name, category, direction, width, height, css, html, text, effects) in enumerate(pages(TEXTS[which], style)):
            if only and only not in name:
                continue
            photo = effects.get("photo")
            zoom = 1
            if photo and "size" in photo:
                zoom = photo["size"][0] / width
            tab = browser.new_page(viewport=dict(width=width, height=height), device_scale_factor=zoom)
            source = output / "page.html"
            source.write_text(f"<!doctype html><html lang=ja><meta charset=utf-8><style>{faces}*{{box-sizing:border-box}}html{{height:100%}}body{{margin:0;height:100%;background:#fff;color:#111}}{css}</style><body>{html}")
            tab.goto(source.resolve().as_uri())
            tab.evaluate("document.fonts.ready")
            overflow = tab.evaluate("[document.documentElement.scrollWidth - innerWidth, document.documentElement.scrollHeight - innerHeight]")
            if max(overflow) > 0:
                raise SystemExit(f"{name} does not fit: {overflow}")
            file = f"{name}.{'png' if 'png' in effects else 'jpg'}"
            digest = pool.submit(finish, tab.screenshot(), style["seed"] * 1000 + i, effects, output / file)
            tab.close()
            source.unlink()
            truth.append(dict(file=file, category=category, direction=direction, kind="photo-like" if photo else "rendered", text=text, sha256=digest))
        browser.close()
        for page in truth:
            page["sha256"] = page["sha256"].result()
    if not only:
        (output / "truth.json").write_text(json.dumps(truth, ensure_ascii=False, indent=1) + "\n")


if __name__ == "__main__":
    main()
