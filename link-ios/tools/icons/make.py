import json, math, os, subprocess, shutil
import numpy as np
import pathops
from PIL import Image, ImageDraw, ImageFilter, ImageFont

OUT = "/tmp/icons"
S = 1024
K = 0.5522847498


# ---------- geometry ----------
def rrect(x, y, w, h, r):
    p = pathops.Path()
    r = min(r, w / 2, h / 2)
    c = r * (1 - K)
    p.moveTo(x + r, y)
    p.lineTo(x + w - r, y)
    p.cubicTo(x + w - c, y, x + w, y + c, x + w, y + r)
    p.lineTo(x + w, y + h - r)
    p.cubicTo(x + w, y + h - c, x + w - c, y + h, x + w - r, y + h)
    p.lineTo(x + r, y + h)
    p.cubicTo(x + c, y + h, x, y + h - c, x, y + h - r)
    p.lineTo(x, y + r)
    p.cubicTo(x, y + c, x + c, y, x + r, y)
    p.close()
    return p


def circle(cx, cy, r):
    return rrect(cx - r, cy - r, 2 * r, 2 * r, r)


def capsule(x1, y1, x2, y2, w):
    r = w / 2
    a = math.atan2(y2 - y1, x2 - x1)
    nx, ny = -math.sin(a) * r, math.cos(a) * r
    q = pathops.Path()
    q.moveTo(x1 + nx, y1 + ny)
    q.lineTo(x2 + nx, y2 + ny)
    q.lineTo(x2 - nx, y2 - ny)
    q.lineTo(x1 - nx, y1 - ny)
    q.close()
    return U(q, circle(x1, y1, r), circle(x2, y2, r))


def op(a, b, o):
    return pathops.op(a, b, o, fix_winding=True)


def U(*ps):
    out = pathops.Path()
    for p in ps:
        out = op(out, p, pathops.PathOp.UNION)
    return out


def D(a, *bs):
    for b in bs:
        a = op(a, b, pathops.PathOp.DIFFERENCE)
    return a


def I(a, b):
    return op(a, b, pathops.PathOp.INTERSECTION)


def path(cmds):
    p = pathops.Path()
    for c in cmds:
        if c[0] == "M": p.moveTo(*c[1:])
        elif c[0] == "L": p.lineTo(*c[1:])
        elif c[0] == "C": p.cubicTo(*c[1:])
        elif c[0] == "Q": p.quadTo(*c[1:])
        else: p.close()
    return p


def svg_d(p):
    def f(v): return ("%.1f" % v).rstrip("0").rstrip(".")
    out = []
    names = {"moveTo": "M", "lineTo": "L", "qCurveTo": "Q", "curveTo": "C", "closePath": "Z", "endPath": ""}
    for verb, pts in p.segments:
        if verb == "qCurveTo" and len(pts) > 2:
            # expand implied on-curve points
            offs, end = pts[:-1], pts[-1]
            for i, o in enumerate(offs):
                e = end if i == len(offs) - 1 else ((o[0] + offs[i + 1][0]) / 2, (o[1] + offs[i + 1][1]) / 2)
                out.append("Q%s %s %s %s" % (f(o[0]), f(o[1]), f(e[0]), f(e[1])))
            continue
        out.append(names[verb] + " ".join("%s %s" % (f(x), f(y)) for x, y in pts))
    return "".join(out)


def write_svg(fn, body):
    with open(fn, "w") as fh:
        fh.write('<svg xmlns="http://www.w3.org/2000/svg" width="1024" height="1024" viewBox="0 0 1024 1024">\n%s\n</svg>\n' % body)


def rpoly(pts):
    """polygon with rounded corners; pts = [(x, y, radius)]"""
    n = len(pts)
    p = pathops.Path()
    def toward(a, b, d):
        l = math.hypot(b[0] - a[0], b[1] - a[1])
        d = min(d, l / 2)
        return (a[0] + (b[0] - a[0]) * d / l, a[1] + (b[1] - a[1]) * d / l)
    for i, (x, y, r) in enumerate(pts):
        s = toward((x, y), pts[i - 1][:2], r)
        e = toward((x, y), pts[(i + 1) % n][:2], r)
        if i == 0: p.moveTo(*s)
        else: p.lineTo(*s)
        p.cubicTo(s[0] + (x - s[0]) * 0.6, s[1] + (y - s[1]) * 0.6,
                  e[0] + (x - e[0]) * 0.6, e[1] + (y - e[1]) * 0.6, *e)
    p.close()
    return p


# ---------- concepts ----------
def concept_a():
    # old set, full frame
    ant = U(capsule(500, 290, 326, 142, 44), capsule(524, 290, 698, 142, 44),
            circle(326, 142, 44), circle(698, 142, 44), circle(512, 318, 90))
    body = U(ant, rrect(96, 276, 832, 570, 164),
             capsule(262, 830, 232, 892, 62), capsule(762, 830, 792, 892, 62))
    # picture tube: gently bulged sides
    l, r, t, b = 174, 668, 352, 770
    cx = (l + r) / 2; cy = (t + b) / 2
    w, h = 96, 96
    screen = path([("M", l + w, t + 8), ("C", cx - 90, t - 8, cx + 90, t - 8, r - w, t + 8),
                   ("C", r - 46, t + 21, r - 16, t + 53, r - 6, t + h),
                   ("C", r + 4, cy - 70, r + 4, cy + 70, r - 6, b - h),
                   ("C", r - 16, b - 53, r - 46, b - 21, r - w, b - 8),
                   ("C", cx + 90, b + 8, cx - 90, b + 8, l + w, b - 8),
                   ("C", l + 46, b - 21, l + 16, b - 53, l + 6, b - h),
                   ("C", l - 4, cy + 70, l - 4, cy - 70, l + 6, t + h),
                   ("C", l + 16, t + 53, l + 46, t + 21, l + w, t + 8), ("Z",)])
    k1 = D(circle(798, 432, 58), rrect(783, 388, 30, 88, 15))
    k2 = D(circle(798, 580, 58), capsule(768, 610, 828, 550, 30))
    slots = [capsule(762, y, 834, y, 34) for y in (690, 750)]
    body = D(body, screen, k1, k2, *slots)
    return [("set", body)]


def concept_b():
    # wraparound visor with a TV shaped hole
    visor = rpoly([(64, 316, 64), (232, 258, 70), (792, 258, 70), (960, 316, 64),
                   (928, 604, 64), (774, 758, 76), (622, 758, 48), (512, 670, 44),
                   (402, 758, 48), (250, 758, 76), (96, 604, 64)])
    tv = U(rrect(296, 402, 432, 228, 66),
           capsule(512, 394, 430, 322, 42), capsule(512, 394, 594, 322, 42))
    screen_island = rrect(352, 456, 320, 120, 30)
    visor = D(visor, tv)
    return [("visor", visor), ("screen", screen_island)]


def concept_c():
    ant = U(capsule(498, 284, 340, 142, 46), capsule(526, 284, 684, 142, 46),
            circle(340, 142, 44), circle(684, 142, 44))
    body = U(ant, rrect(96, 266, 832, 578, 176),
             capsule(278, 830, 250, 892, 62), capsule(746, 830, 774, 892, 62))
    sun = D(circle(512, 556, 218), rrect(250, 560, 524, 36, 0), rrect(250, 642, 524, 44, 0),
            rrect(250, 732, 524, 80, 0))
    body = D(body, sun)
    return [("set", body)]


def concept_d():
    tv = U(rrect(76, 244, 752, 522, 150),
           capsule(468, 262, 348, 148, 44), capsule(468, 262, 588, 148, 44),
           circle(348, 148, 42), circle(588, 148, 42),
           rrect(300, 740, 96, 110, 0), capsule(232, 846, 464, 846, 60))
    tv = D(tv, rrect(172, 340, 560, 330, 62))
    tv = D(tv, rrect(524, 392, 470, 580, 146))
    phone = rrect(564, 432, 384, 474, 108)
    phone = D(phone, rrect(636, 526, 240, 300, 40), capsule(722, 479, 790, 479, 32))
    return [("tv", tv), ("phone", phone)]


# colors: (top, bottom)
CONCEPTS = [
    dict(key="A-retro-set", letter="A", name="Retro Set", make=concept_a,
         bg=("#FFF6F9", "#FFDCEA"),
         light={"set": ("#FF7FB3", "#EC4C8F")},
         dark={"set": ("#FF9EC6", "#F4679F")}),
    dict(key="B-visor-screen", letter="B", name="Visor Screen", make=concept_b,
         bg=("#FF9DC3", "#F86AA2"),
         light={"visor": ("#FFFFFF", "#FFEAF3"), "screen": ("#FFFFFF", "#FFEFF6")},
         dark={"visor": ("#FF9DC6", "#EE5C9B"), "screen": ("#FFC1DA", "#FF92BF")}),
    dict(key="C-sunset-cut", letter="C", name="Sunset Cutout", make=concept_c,
         bg=("#FFF8F2", "#FFE3DF"),
         light={"set": ("#FF9478", "#F24E8E")},
         dark={"set": ("#FFAB8F", "#F9639F")}),
    dict(key="D-tv-and-phone", letter="D", name="TV and Phone", make=concept_d,
         bg=("#FCF3FF", "#F1DCF8"),
         light={"tv": ("#D877CC", "#B052BC"), "phone": ("#FF7FB0", "#EE4A8C")},
         dark={"tv": ("#EFA0DC", "#CC6FC8"), "phone": ("#FF9CC2", "#F86AA4")}),
]
DARK_BG = ("#2E1F28", "#140D12")
TINT = np.array([150, 190, 255], np.float32)  # example user tint


def hexrgb(h):
    return np.array([int(h[i:i + 2], 16) for i in (1, 3, 5)], np.float32)


def vgrad(c1, c2, y0=0, y1=S):
    t = np.clip((np.arange(S, dtype=np.float32) - y0) / max(1, y1 - y0), 0, 1)[:, None]
    col = hexrgb(c1)[None, :] * (1 - t) + hexrgb(c2)[None, :] * t
    return np.repeat(col[:, None, :], S, 1)


def alpha_of(svgfile):
    tmp = "/tmp/icons/_src/_m.png"
    subprocess.run(["rsvg-convert", "-w", str(S), "-h", str(S), svgfile, "-o", tmp], check=True)
    return np.asarray(Image.open(tmp).convert("RGBA"))[:, :, 3].astype(np.float32) / 255


def blur(a, r):
    im = Image.fromarray((np.clip(a, 0, 1) * 255).astype(np.uint8)).resize((S // 4, S // 4), Image.BILINEAR)
    im = im.filter(ImageFilter.GaussianBlur(r / 4)).resize((S, S), Image.BILINEAR)
    return np.asarray(im).astype(np.float32) / 255


def shift(a, dx, dy):
    return np.asarray(Image.fromarray((a * 255).astype(np.uint8)).transform(
        (S, S), Image.AFFINE, (1, 0, -dx, 0, 1, -dy), Image.BILINEAR)).astype(np.float32) / 255


def over(base, col, a):
    a = a[:, :, None]
    base *= (1 - a)
    base += col * a


def wallpaper():
    yy, xx = np.mgrid[0:S, 0:S].astype(np.float32) / S
    base = vgrad("#8FA3B8", "#5F6F86").copy()
    for cx, cy, r, col in [(0.15, 0.2, 0.45, "#E7C9B5"), (0.9, 0.35, 0.4, "#9CC3C9"), (0.5, 1.0, 0.5, "#6B5E86")]:
        w = np.exp(-(((xx - cx) ** 2 + (yy - cy) ** 2) / (r * r / 1.6)))
        over(base, hexrgb(col), w * 0.9)
    return base


def render(c, look, masks):
    ys = np.where(np.max(np.stack(list(masks.values())), 0).max(1) > 0.5)[0]
    y0, y1 = ys[0], ys[-1]
    if look == "light":
        img = vgrad(*c["bg"]).copy()
        shadow_col = hexrgb(c["bg"][1]) * np.array([0.72, 0.42, 0.56], np.float32)
        shadow_a = 0.30
    elif look == "dark":
        img = vgrad(*DARK_BG).copy()
        shadow_col, shadow_a = np.zeros(3, np.float32), 0.55
    elif look == "tinted":
        img = vgrad("#1F232C", "#0E1015").copy()
        shadow_col, shadow_a = np.zeros(3, np.float32), 0.5
    else:
        img = wallpaper()
        soft = np.asarray(Image.fromarray(img.astype(np.uint8)).resize((256, 256)).filter(
            ImageFilter.GaussianBlur(14)).resize((S, S), Image.BILINEAR)).astype(np.float32)
        img = soft * 0.82 + 255 * 0.18
        shadow_col, shadow_a = np.array([30, 36, 50], np.float32), 0.25
    for name, m in masks.items():
        sh = blur(shift(m, 0, 18), 24)
        over(img, shadow_col, sh * (1 - m) * shadow_a)
        if look in ("light", "dark"):
            col = vgrad(*c[look][name], y0, y1)
            op_ = 0.95
        elif look == "tinted":
            col = vgrad("#FFFFFF", "#D9D9D9", y0, y1) / 255 * TINT
            op_ = 0.96
        else:
            col = vgrad("#FFFFFF", "#F4F6FA", y0, y1).copy()
            op_ = 0.74
        # slight translucency: what is behind shows through, softened
        fill = col * op_ + img * (1 - op_)
        # soft inner light and rim
        inner = m * (1 - blur(shift(m, 0, 14), 16))
        over(fill, np.float32(255), np.clip(inner, 0, 1) * (0.45 if look != "dark" else 0.30))
        rim_top = m * (1 - shift(m, 2.5, 4))
        rim_bot = m * (1 - shift(m, -2, -3))
        over(fill, np.float32(255), np.clip(rim_top, 0, 1) * 0.85)
        over(fill, np.float32(255), np.clip(rim_bot, 0, 1) * 0.35)
        over(img, fill, m)
    return Image.fromarray(np.clip(img, 0, 255).astype(np.uint8))


# ---------- continuous corner mask ----------
def squircle_mask(size, ss=4):
    n = size * ss
    r = 0.2237 * n
    # continuous corner (smooth curvature), top-right corner in local coords
    def bez(p0, p1, p2, p3, k=30):
        t = np.linspace(0, 1, k)[:, None]
        return ((1 - t) ** 3) * p0 + 3 * ((1 - t) ** 2) * t * p1 + 3 * (1 - t) * t * t * p2 + t ** 3 * p3
    def P(a, b): return np.array([n - a * r, b * r])  # a from right, b from top
    segs = [
        (P(1.528665, 0), P(1.088493, 0), P(0.868407, 0), P(0.631494, 0.074911)),
        (P(0.631494, 0.074911), P(0.372824, 0.16906), P(0.16906, 0.372824), P(0.074911, 0.631494)),
        (P(0.074911, 0.631494), P(0, 0.868407), P(0, 1.088493), P(0, 1.528665)),
    ]
    tr = np.concatenate([bez(*s) for s in segs])
    br = np.stack([tr[::-1, 0], n - tr[::-1, 1]], 1)
    bl = np.stack([n - tr[:, 0], n - tr[:, 1]], 1)
    tl = np.stack([n - tr[::-1, 0], tr[::-1, 1]], 1)
    pts = np.concatenate([tr, br, bl, tl])
    im = Image.new("L", (n, n), 0)
    ImageDraw.Draw(im).polygon([tuple(p) for p in pts], fill=255)
    return im.resize((size, size), Image.LANCZOS)


def tile(img, size):
    t = img.resize((size, size), Image.LANCZOS).convert("RGBA")
    t.putalpha(squircle_mask(size))
    return t


# ---------- .icon ----------
def srgb(h, a=1.0):
    r, g, b = hexrgb(h) / 255
    return "srgb:%.5f,%.5f,%.5f,%.5f" % (r, g, b, a)


def mid(pair):
    v = (hexrgb(pair[0]) + hexrgb(pair[1])) / 2
    return "#%02X%02X%02X" % tuple(int(round(x)) for x in v)


def write_icon(c, names, folder):
    icon = os.path.join(folder, "VisorLink.icon")
    shutil.rmtree(icon, ignore_errors=True)
    os.makedirs(icon + "/Assets")
    groups = []
    for name in reversed(names):  # front layer first
        shutil.copy(os.path.join(folder, "foreground-%s.svg" % name), icon + "/Assets/%s.svg" % name)
        groups.append({
            "name": name,
            "layers": [{
                "name": name, "image-name": name + ".svg", "glass": True,
                "fill-specializations": [
                    {"value": {"automatic-gradient": srgb(mid(c["light"][name]))}},
                    {"appearance": "dark", "value": {"automatic-gradient": srgb(mid(c["dark"][name]))}},
                    {"appearance": "tinted", "value": {"solid": "gray:1.00000,1.00000"}},
                ],
            }],
            "shadow": {"kind": "neutral", "opacity": 0.35},
            "translucency": {"enabled": True, "value": 0.25},
            "specular": True,
        })
    doc = {
        "fill-specializations": [
            {"value": {"automatic-gradient": srgb(mid(c["bg"]))}},
            {"appearance": "dark", "value": {"automatic-gradient": srgb(mid(DARK_BG))}},
        ],
        "groups": groups,
        "supported-platforms": {"squares": "shared"},
    }
    with open(icon + "/icon.json", "w") as fh:
        json.dump(doc, fh, indent=2)


# ---------- main ----------
def main():
    renders = {}
    for c in CONCEPTS:
        folder = os.path.join(OUT, c["key"])
        os.makedirs(folder, exist_ok=True)
        for f in os.listdir(folder):
            if f.endswith(".svg") or f.endswith(".png"):
                os.remove(os.path.join(folder, f))
        write_svg(folder + "/background.svg",
                  '<defs><linearGradient id="g" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="%s"/><stop offset="1" stop-color="%s"/></linearGradient></defs>\n<rect width="1024" height="1024" fill="url(#g)"/>' % c["bg"])
        masks, names = {}, []
        for name, p in c["make"]():
            fn = folder + "/foreground-%s.svg" % name
            write_svg(fn, '<path fill="%s" d="%s"/>' % (mid(c["light"][name]), svg_d(p)))
            masks[name] = alpha_of(fn)
            names.append(name)
        write_icon(c, names, folder)
        renders[c["key"]] = {}
        for look in ("light", "dark", "clear", "tinted"):
            im = render(c, look, masks)
            renders[c["key"]][look] = im
        tile(renders[c["key"]]["light"], 1024).save(folder + "/preview-light-simulated.png")
    sheet(renders)


def font(sz, w="Regular"):
    return ImageFont.truetype("/usr/share/fonts/opentype/inter/Inter-%s.otf" % w, sz)


def sheet(renders):
    W, TS, GAP, X0 = 1800, 320, 36, 70
    ROW = TS + 140
    H = 250 + ROW * 4 + 40
    page = Image.new("RGB", (W, H), (243, 242, 244))
    d = ImageDraw.Draw(page)
    ink, grey = (32, 30, 36), (105, 100, 112)
    d.text((X0, 44), "Visor Link icon options", font=font(64, "Bold"), fill=ink)
    d.text((X0, 130), "Glass, shadows and the four looks are my simulation, not Apple's rendering.", font=font(34), fill=grey)
    xs = [X0 + i * (TS + GAP) for i in range(4)]
    sx = xs[-1] + TS + 70
    for x, lab in zip(xs, ["Light", "Dark", "Clear", "Tinted"]):
        d.text((x + TS / 2, 210), lab, font=font(40, "SemiBold"), fill=ink, anchor="mm")
    d.text((sx + 100, 210), "At 60 px", font=font(40, "SemiBold"), fill=ink, anchor="mm")
    y = 250
    for c in CONCEPTS:
        d.line((X0, y + 6, W - X0, y + 6), fill=(218, 215, 222), width=2)
        d.text((X0, y + 34), "%s  %s" % (c["letter"], c["name"]), font=font(52, "Bold"), fill=ink)
        ty = y + 116
        for x, look in zip(xs, ["light", "dark", "clear", "tinted"]):
            t = tile(renders[c["key"]][look], TS)
            page.paste(t, (x, ty), t)
        # 60 px home screen test: light and dark, true size
        for i, look in enumerate(["light", "dark"]):
            t = tile(renders[c["key"]][look], 60)
            page.paste(t, (sx + 30 + i * 80, ty + TS // 2 - 30), t)
        y += ROW
    page.save(OUT + "/icon-options.png")


if __name__ == "__main__":
    main()
