#!/usr/bin/env python3
"""Render Denaro Play Store / F-Droid cards and framed README screenshots."""

from __future__ import annotations

import argparse
import html
import io
import math
import subprocess
from dataclasses import dataclass
from pathlib import Path
from typing import Sequence

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

CARD_WIDTH = 1080
CARD_HEIGHT = 1920

FONT_EXTRABOLD = "/usr/share/fonts/TTF/OpenSans-ExtraBold.ttf"
FONT_SEMIBOLD = "/usr/share/fonts/TTF/OpenSans-SemiBold.ttf"


@dataclass(frozen=True)
class BackdropTheme:
    grad_top: str
    grad_mid: str
    grad_bottom: str
    glow_color: str
    glow_opacity: float
    wave_color_a: str
    wave_opacity_a: float
    wave_color_b: str
    wave_opacity_b: float
    title_color: str
    subtitle_color: str
    shadow_rgba: tuple[int, int, int, int]
    rim_top: str
    rim_bottom: str


BACKDROPS: dict[str, BackdropTheme] = {
    "forest": BackdropTheme(
        grad_top="#00442F",
        grad_mid="#002D1E",
        grad_bottom="#071611",
        glow_color="#2B8A67",
        glow_opacity=0.38,
        wave_color_a="#8DD5B3",
        wave_opacity_a=0.10,
        wave_color_b="#A8F2CE",
        wave_opacity_b=0.06,
        title_color="#F4FBF7",
        subtitle_color="#B7DEC9",
        shadow_rgba=(0, 14, 9, 130),
        rim_top="#5C756A",
        rim_bottom="#25312C",
    ),
    "mint": BackdropTheme(
        grad_top="#F3FBF6",
        grad_mid="#E1F2E8",
        grad_bottom="#CBE5D7",
        glow_color="#FFFFFF",
        glow_opacity=0.72,
        wave_color_a="#1F6A4E",
        wave_opacity_a=0.07,
        wave_color_b="#006C4C",
        wave_opacity_b=0.05,
        title_color="#0A261C",
        subtitle_color="#355547",
        shadow_rgba=(9, 38, 28, 72),
        rim_top="#4D5953",
        rim_bottom="#222925",
    ),
    "slate": BackdropTheme(
        grad_top="#193C4A",
        grad_mid="#102832",
        grad_bottom="#09161C",
        glow_color="#3D768C",
        glow_opacity=0.34,
        wave_color_a="#A5CCDF",
        wave_opacity_a=0.10,
        wave_color_b="#C1E8FB",
        wave_opacity_b=0.06,
        title_color="#F1F9FC",
        subtitle_color="#B4D4DF",
        shadow_rgba=(3, 14, 20, 135),
        rim_top="#58707A",
        rim_bottom="#243137",
    ),
}


@dataclass(frozen=True)
class SlideSpec:
    order: int
    key: str
    scenario: str
    ui_theme: str
    backdrop: str
    copy: dict[str, tuple[str, str]]


SLIDES: list[SlideSpec] = [
    SlideSpec(
        order=1,
        key="dashboard",
        scenario="home",
        ui_theme="light",
        backdrop="forest",
        copy={
            "en": ("Your month at a glance", "Balances, cash flow, and budgets"),
            "it": ("Il tuo mese a colpo d'occhio", "Saldi, flusso di cassa e budget"),
            "es": ("Tu mes de un vistazo", "Saldos, flujo de caja y presupuestos"),
        },
    ),
    SlideSpec(
        order=2,
        key="insights",
        scenario="insights",
        ui_theme="dark",
        backdrop="mint",
        copy={
            "en": ("Spot spending trends", "Six-month cash flow and categories"),
            "it": ("Scopri i tuoi trend", "Andamento a 6 mesi e categorie"),
            "es": ("Detecta tus tendencias", "Flujo de 6 meses y categorías"),
        },
    ),
    SlideSpec(
        order=3,
        key="accounts",
        scenario="accounts",
        ui_theme="light",
        backdrop="slate",
        copy={
            "en": ("Every account together", "Multiple currencies and savings goals"),
            "it": ("Tutti i conti insieme", "Più valute e obiettivi di risparmio"),
            "es": ("Todas tus cuentas juntas", "Varias monedas y metas de ahorro"),
        },
    ),
    SlideSpec(
        order=4,
        key="activity",
        scenario="activity",
        ui_theme="dark",
        backdrop="mint",
        copy={
            "en": ("Every movement in order", "Filter income, expenses, and transfers"),
            "it": ("Ogni movimento in ordine", "Filtra entrate, spese e trasferimenti"),
            "es": ("Cada movimiento en orden", "Filtra ingresos, gastos y transferencias"),
        },
    ),
    SlideSpec(
        order=5,
        key="search",
        scenario="search",
        ui_theme="light",
        backdrop="forest",
        copy={
            "en": ("Find any transaction fast", "Instant fuzzy search across fields"),
            "it": ("Trova subito ogni movimento", "Ricerca istantanea su ogni campo"),
            "es": ("Encuentra cualquier gasto", "Búsqueda rápida en todos los campos"),
        },
    ),
    SlideSpec(
        order=6,
        key="debts",
        scenario="debts",
        ui_theme="dark",
        backdrop="slate",
        copy={
            "en": ("Track debts and credits", "Due dates, contacts, and repayments"),
            "it": ("Debiti e crediti chiari", "Scadenze, controparti e rimborsi"),
            "es": ("Deudas y créditos claros", "Vencimientos, contactos y pagos"),
        },
    ),
    SlideSpec(
        order=7,
        key="categories",
        scenario="categories",
        ui_theme="light",
        backdrop="mint",
        copy={
            "en": ("Organize money your way", "Custom icons, colors, and groups"),
            "it": ("Organizza a modo tuo", "Icone, colori e sottocategorie"),
            "es": ("Organiza a tu manera", "Iconos, colores y subcategorías"),
        },
    ),
    SlideSpec(
        order=8,
        key="scheduled",
        scenario="account_detail",
        ui_theme="dark",
        backdrop="forest",
        copy={
            "en": ("Recurring bills on track", "Salary, rent, and subscriptions"),
            "it": ("Ricorrenze sotto controllo", "Stipendio, affitto e abbonamenti"),
            "es": ("Pagos recurrentes al día", "Salario, alquiler y suscripciones"),
        },
    ),
]

README_SCENARIOS = ("home", "insights", "accounts", "activity", "search", "debts")

LISTING_LOCALES = {
    "en": "en-US",
    "it": "it-IT",
    "es": "es-ES",
}


def measure_text(text: str, font: ImageFont.FreeTypeFont) -> float:
    return font.getlength(text)


def wrap_balanced(text: str, font_path: str, font_size: int, max_width: int) -> list[str]:
    font = ImageFont.truetype(font_path, font_size)
    if measure_text(text, font) <= max_width:
        return [text]

    words = text.split()
    best: tuple[str, str] | None = None
    best_score = float("inf")
    for idx in range(1, len(words)):
        left = " ".join(words[:idx])
        right = " ".join(words[idx:])
        lw = measure_text(left, font)
        rw = measure_text(right, font)
        score = max(lw, rw) + abs(lw - rw) * 0.15
        if len(words[idx - 1]) <= 2:
            score += 140
        if lw > max_width or rw > max_width:
            score += 2000
        if score < best_score:
            best_score = score
            best = (left, right)

    assert best is not None
    return [best[0], best[1]]


def rounded_rect_mask(width: int, height: int, radius: int, scale: int = 4) -> Image.Image:
    big = Image.new("L", (width * scale, height * scale), 0)
    draw = ImageDraw.Draw(big)
    draw.rounded_rectangle(
        (0, 0, width * scale - 1, height * scale - 1),
        radius=radius * scale,
        fill=255,
    )
    return big.resize((width, height), Image.Resampling.LANCZOS)


def render_svg_to_image(svg: str, width: int, height: int) -> Image.Image:
    proc = subprocess.run(
        ["rsvg-convert", "-w", str(width), "-h", str(height)],
        input=svg.encode("utf-8"),
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        check=True,
    )
    return Image.open(io.BytesIO(proc.stdout)).convert("RGBA")


def build_panoramic_wave_path(total_width: int, base_y: float, amp: float, phase: float, cycles: float) -> str:
    steps = 48
    points: list[tuple[float, float]] = []
    for i in range(steps + 1):
        x = (total_width * i) / steps
        t = (i / steps) * cycles * 2.0 * math.pi + phase
        y = base_y + math.sin(t) * amp + math.cos(t * 0.5) * (amp * 0.35)
        points.append((x, y))
    parts = [f"M {points[0][0]:.1f},{points[0][1]:.1f}"]
    for x, y in points[1:]:
        parts.append(f"L {x:.1f},{y:.1f}")
    parts.append(f"L {total_width},{CARD_HEIGHT + 80}")
    parts.append(f"L 0,{CARD_HEIGHT + 80} Z")
    return " ".join(parts)


def build_card_background_svg(
    slide_index: int,
    total_slides: int,
    theme: BackdropTheme,
    headline_lines: Sequence[str],
    subtitle_lines: Sequence[str],
    header_bottom: int,
    headline_size: int,
    subtitle_size: int,
) -> str:
    total_width = CARD_WIDTH * total_slides
    shift_x = -slide_index * CARD_WIDTH
    wave_a = build_panoramic_wave_path(total_width, base_y=1240, amp=165, phase=0.4, cycles=1.6)
    wave_b = build_panoramic_wave_path(total_width, base_y=1520, amp=140, phase=2.2, cycles=1.2)

    headline_lh = int(headline_size * 1.12)
    subtitle_lh = int(subtitle_size * 1.32)
    gap = 26
    total_text_h = (
        len(headline_lines) * headline_lh
        + gap
        + len(subtitle_lines) * subtitle_lh
    )
    # Optically center text block in header zone with slight upward poise.
    top_y = (header_bottom - total_text_h) / 2.0 + 10.0

    text_elements: list[str] = []
    cur_y = top_y + headline_size * 0.86
    for line in headline_lines:
        text_elements.append(
            f'<text x="{CARD_WIDTH / 2:.1f}" y="{cur_y:.1f}" '
            f'text-anchor="middle" font-family="Open Sans" font-weight="800" '
            f'font-size="{headline_size}" letter-spacing="-1.0" '
            f'fill="{theme.title_color}">{html.escape(line)}</text>'
        )
        cur_y += headline_lh

    cur_y = cur_y - headline_lh + gap + subtitle_size * 0.92
    for line in subtitle_lines:
        text_elements.append(
            f'<text x="{CARD_WIDTH / 2:.1f}" y="{cur_y:.1f}" '
            f'text-anchor="middle" font-family="Open Sans" font-weight="600" '
            f'font-size="{subtitle_size}" letter-spacing="-0.1" '
            f'fill="{theme.subtitle_color}">{html.escape(line)}</text>'
        )
        cur_y += subtitle_lh

    return f"""<svg xmlns="http://www.w3.org/2000/svg" width="{CARD_WIDTH}" height="{CARD_HEIGHT}" viewBox="0 0 {CARD_WIDTH} {CARD_HEIGHT}">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="0.18" y2="1">
      <stop offset="0%" stop-color="{theme.grad_top}" />
      <stop offset="52%" stop-color="{theme.grad_mid}" />
      <stop offset="100%" stop-color="{theme.grad_bottom}" />
    </linearGradient>
    <radialGradient id="glow" cx="50%" cy="46%" r="54%">
      <stop offset="0%" stop-color="{theme.glow_color}" stop-opacity="{theme.glow_opacity}" />
      <stop offset="100%" stop-color="{theme.glow_color}" stop-opacity="0" />
    </radialGradient>
  </defs>
  <rect width="{CARD_WIDTH}" height="{CARD_HEIGHT}" fill="url(#bg)" />
  <rect width="{CARD_WIDTH}" height="{CARD_HEIGHT}" fill="url(#glow)" />
  <g transform="translate({shift_x}, 0)">
    <path d="{wave_a}" fill="{theme.wave_color_a}" fill-opacity="{theme.wave_opacity_a}" />
    <path d="{wave_b}" fill="{theme.wave_color_b}" fill-opacity="{theme.wave_opacity_b}" />
  </g>
  {"".join(text_elements)}
</svg>"""


def build_phone_bezel_svg(
    outer_w: int,
    outer_h: int,
    bezel: int,
    outer_radius: int,
    inner_radius: int,
    rim_top: str,
    rim_bottom: str,
    with_buttons: bool = True,
) -> str:
    btn_pad = 6 if with_buttons else 0
    svg_w = outer_w + btn_pad
    screen_w = outer_w - 2 * bezel
    screen_h = outer_h - 2 * bezel

    buttons_svg = ""
    if with_buttons:
        vol_y = int(outer_h * 0.21)
        vol_h = int(outer_h * 0.085)
        pwr_y = int(outer_h * 0.33)
        pwr_h = int(outer_h * 0.055)
        buttons_svg = f"""
  <rect x="{outer_w - 2}" y="{vol_y}" width="6" height="{vol_h}" rx="3" fill="{rim_top}" opacity="0.85" />
  <rect x="{outer_w - 2}" y="{pwr_y}" width="6" height="{pwr_h}" rx="3" fill="{rim_top}" opacity="0.85" />"""

    return f"""<svg xmlns="http://www.w3.org/2000/svg" width="{svg_w}" height="{outer_h}" viewBox="0 0 {svg_w} {outer_h}">
  <defs>
    <linearGradient id="shell" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="#222925" />
      <stop offset="50%" stop-color="#141916" />
      <stop offset="100%" stop-color="#0E1210" />
    </linearGradient>
    <linearGradient id="rim" x1="0" y1="0" x2="0.3" y2="1">
      <stop offset="0%" stop-color="{rim_top}" />
      <stop offset="100%" stop-color="{rim_bottom}" />
    </linearGradient>
  </defs>{buttons_svg}
  <rect x="0" y="0" width="{outer_w}" height="{outer_h}" rx="{outer_radius}" fill="url(#shell)" />
  <rect x="1.5" y="1.5" width="{outer_w - 3}" height="{outer_h - 3}" rx="{outer_radius - 1.5}" fill="none" stroke="url(#rim)" stroke-width="3" />
  <rect x="{bezel - 1}" y="{bezel - 1}" width="{screen_w + 2}" height="{screen_h + 2}" rx="{inner_radius + 1}" fill="#050706" />
</svg>"""


def compose_phone_mockup(
    screenshot_path: Path,
    screen_w: int,
    bezel: int,
    screen_radius: int,
    rim_top: str,
    rim_bottom: str,
    with_buttons: bool = True,
) -> tuple[Image.Image, int, int]:
    """Returns (phone_rgba_image, outer_w, outer_h)."""
    raw = Image.open(screenshot_path).convert("RGBA")
    scale = screen_w / raw.width
    screen_h = round(raw.height * scale)
    resized = raw.resize((screen_w, screen_h), Image.Resampling.LANCZOS)

    mask = rounded_rect_mask(screen_w, screen_h, screen_radius)
    clipped = Image.new("RGBA", (screen_w, screen_h), (0, 0, 0, 0))
    clipped.paste(resized, (0, 0), mask)

    outer_w = screen_w + 2 * bezel
    outer_h = screen_h + 2 * bezel
    outer_radius = screen_radius + bezel

    btn_pad = 6 if with_buttons else 0
    bezel_svg = build_phone_bezel_svg(
        outer_w=outer_w,
        outer_h=outer_h,
        bezel=bezel,
        outer_radius=outer_radius,
        inner_radius=screen_radius,
        rim_top=rim_top,
        rim_bottom=rim_bottom,
        with_buttons=with_buttons,
    )
    frame = render_svg_to_image(bezel_svg, outer_w + btn_pad, outer_h)
    frame.alpha_composite(clipped, (bezel, bezel))
    return frame, outer_w, outer_h


def make_drop_shadow(
    outer_w: int,
    outer_h: int,
    outer_radius: int,
    color: tuple[int, int, int, int],
    blur_radius: int,
    pad: int,
) -> Image.Image:
    w = outer_w + 2 * pad
    h = outer_h + 2 * pad
    shape = rounded_rect_mask(outer_w, outer_h, outer_radius)
    alpha = Image.new("L", (w, h), 0)
    alpha.paste(shape, (pad, pad))
    alpha = alpha.filter(ImageFilter.GaussianBlur(blur_radius))
    r, g, b, max_a = color
    scaled_alpha = alpha.point(lambda p: int(p * max_a / 255))
    shadow = Image.new("RGBA", (w, h), (r, g, b, 0))
    shadow.putalpha(scaled_alpha)
    return shadow


def alpha_paste_clipped(canvas: Image.Image, overlay: Image.Image, x: int, y: int) -> None:
    src_x0 = max(0, -x)
    src_y0 = max(0, -y)
    dst_x0 = max(0, x)
    dst_y0 = max(0, y)
    w = min(overlay.width - src_x0, canvas.width - dst_x0)
    h = min(overlay.height - src_y0, canvas.height - dst_y0)
    if w <= 0 or h <= 0:
        return
    crop = overlay.crop((src_x0, src_y0, src_x0 + w, src_y0 + h))
    canvas.alpha_composite(crop, (dst_x0, dst_y0))


def render_store_card(
    raw_dir: Path,
    play_dir: Path,
    locale: str,
    slide_index: int,
    total_slides: int,
    slide: SlideSpec,
) -> Path:
    theme = BACKDROPS[slide.backdrop]
    headline, subtitle = slide.copy[locale]

    headline_size = 70
    subtitle_size = 31
    max_text_w = CARD_WIDTH - 160

    headline_lines = wrap_balanced(headline, FONT_EXTRABOLD, headline_size, max_text_w)
    if len(headline_lines) == 2 and any(
        measure_text(line, ImageFont.truetype(FONT_EXTRABOLD, headline_size)) > max_text_w
        for line in headline_lines
    ):
        headline_size = 64
        headline_lines = wrap_balanced(headline, FONT_EXTRABOLD, headline_size, max_text_w)

    subtitle_lines = wrap_balanced(subtitle, FONT_SEMIBOLD, subtitle_size, max_text_w)

    phone_top = 360
    screen_w = 840
    bezel = 22
    screen_radius = 48
    outer_radius = screen_radius + bezel

    bg_svg = build_card_background_svg(
        slide_index=slide_index,
        total_slides=total_slides,
        theme=theme,
        headline_lines=headline_lines,
        subtitle_lines=subtitle_lines,
        header_bottom=phone_top,
        headline_size=headline_size,
        subtitle_size=subtitle_size,
    )
    canvas = render_svg_to_image(bg_svg, CARD_WIDTH, CARD_HEIGHT)

    raw_path = raw_dir / f"{locale}-{slide.scenario}-{slide.ui_theme}.png"
    phone, outer_w, outer_h = compose_phone_mockup(
        screenshot_path=raw_path,
        screen_w=screen_w,
        bezel=bezel,
        screen_radius=screen_radius,
        rim_top=theme.rim_top,
        rim_bottom=theme.rim_bottom,
        with_buttons=True,
    )

    phone_x = (CARD_WIDTH - outer_w) // 2

    # Soft wide ambient shadow + tighter contact shadow.
    pad = 96
    ambient = make_drop_shadow(outer_w, outer_h, outer_radius, theme.shadow_rgba, blur_radius=42, pad=pad)
    alpha_paste_clipped(canvas, ambient, phone_x - pad, phone_top - pad + 26)

    tight_color = (theme.shadow_rgba[0], theme.shadow_rgba[1], theme.shadow_rgba[2], int(theme.shadow_rgba[3] * 0.7))
    tight = make_drop_shadow(outer_w, outer_h, outer_radius, tight_color, blur_radius=14, pad=pad)
    alpha_paste_clipped(canvas, tight, phone_x - pad, phone_top - pad + 10)

    alpha_paste_clipped(canvas, phone, phone_x, phone_top)

    listing_locale = LISTING_LOCALES[locale]
    out_dir = play_dir / listing_locale / "graphics" / "phone-screenshots"
    out_dir.mkdir(parents=True, exist_ok=True)
    out_path = out_dir / f"{slide.order}-{slide.key}.png"
    canvas.convert("RGB").save(out_path, format="PNG", optimize=True)
    return out_path


def render_readme_phone(raw_path: Path, out_path: Path) -> Path:
    screen_w = 540
    bezel = 16
    screen_radius = 34
    outer_radius = screen_radius + bezel

    phone, outer_w, outer_h = compose_phone_mockup(
        screenshot_path=raw_path,
        screen_w=screen_w,
        bezel=bezel,
        screen_radius=screen_radius,
        rim_top="#627069",
        rim_bottom="#36403B",
        with_buttons=True,
    )

    pad_x = 26
    pad_top = 18
    pad_bottom = 34
    canvas_w = outer_w + 2 * pad_x + 4
    canvas_h = outer_h + pad_top + pad_bottom
    canvas = Image.new("RGBA", (canvas_w, canvas_h), (0, 0, 0, 0))

    shadow_pad = 40
    shadow = make_drop_shadow(
        outer_w,
        outer_h,
        outer_radius,
        color=(6, 18, 13, 62),
        blur_radius=16,
        pad=shadow_pad,
    )
    # Composite shadow safely onto transparent canvas with clipping handled by crop.
    sx = pad_x - shadow_pad
    sy = pad_top - shadow_pad + 10
    alpha_paste_clipped(canvas, shadow, sx, sy)
    alpha_paste_clipped(canvas, phone, pad_x, pad_top)

    out_path.parent.mkdir(parents=True, exist_ok=True)
    canvas.save(out_path, format="PNG", optimize=True)
    return out_path


def required_captures(locales: Sequence[str]) -> list[tuple[str, str, str]]:
    seen: set[tuple[str, str, str]] = set()
    ordered: list[tuple[str, str, str]] = []

    def add(locale: str, theme: str, scenario: str) -> None:
        key = (locale, theme, scenario)
        if key not in seen:
            seen.add(key)
            ordered.append(key)

    for locale in locales:
        if locale == "en":
            for scenario in README_SCENARIOS:
                add("en", "light", scenario)
                add("en", "dark", scenario)
        for slide in SLIDES:
            add(locale, slide.ui_theme, slide.scenario)
    return ordered


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--raw-dir", type=Path)
    parser.add_argument("--readme-dir", type=Path)
    parser.add_argument("--play-dir", type=Path)
    parser.add_argument(
        "--list-captures",
        nargs="+",
        metavar="LOCALE",
        help="Print required 'locale theme scenario' capture triples and exit.",
    )
    args = parser.parse_args()

    if args.list_captures:
        for locale, theme, scenario in required_captures(args.list_captures):
            print(f"{locale} {theme} {scenario}")
        return

    if not (args.raw_dir and args.readme_dir and args.play_dir):
        parser.error("--raw-dir, --readme-dir, and --play-dir are required when rendering")

    # Clean old README screen captures (keep store badges untouched).
    for old_name in (
        "home.png",
        "accounts.png",
        "activity.png",
        "debts.png",
        "insights.png",
        "search.png",
    ):
        old_path = args.readme_dir / old_name
        if old_path.exists():
            old_path.unlink()

    for scenario in README_SCENARIOS:
        for theme in ("light", "dark"):
            raw = args.raw_dir / f"en-{scenario}-{theme}.png"
            out = args.readme_dir / f"{scenario}-{theme}.png"
            render_readme_phone(raw, out)

    for locale, listing_locale in LISTING_LOCALES.items():
        screenshots_dir = args.play_dir / listing_locale / "graphics" / "phone-screenshots"
        if screenshots_dir.exists():
            for existing in screenshots_dir.glob("*.png"):
                existing.unlink()
        for idx, slide in enumerate(SLIDES):
            render_store_card(
                raw_dir=args.raw_dir,
                play_dir=args.play_dir,
                locale=locale,
                slide_index=idx,
                total_slides=len(SLIDES),
                slide=slide,
            )


if __name__ == "__main__":
    main()
