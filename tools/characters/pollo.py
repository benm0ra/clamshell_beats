import math, random
from PIL import Image, ImageDraw
W, H = 96, 60; S = 12                      # dots; sub-resolution per dot for shape sampling
OFF = (21, 24, 30)
C = {
 'body': (236, 232, 222), 'shade': (176, 170, 158), 'wing': (196, 188, 172), 'hackle': (255, 222, 140),
 'tail': (40, 120, 112), 'tailhi': (90, 200, 178), 'comb': (232, 52, 60), 'combd': (150, 28, 36),
 'beak': (255, 170, 40), 'leg': (255, 140, 30), 'eye': (0, 0, 0), 'shine': (255, 255, 255),
 'white': (232, 236, 241), 'grey': (120, 128, 140), 'dark': (60, 66, 76), 'orange': (255, 106, 19),
 'glow': (120, 96, 40), 'glow2': (170, 136, 52), 'feather': (210, 204, 190), 'black': (0, 0, 0),
}
GLY = {'Z': ["#####", "...#.", "..#..", ".#...", "#####"], 'z': [".....", "####.", "..#..", ".#...", "####."],
       'N': ["..##.", "..#.#", "..#..", "###..", "##..."]}

def frame(state, seed=3, bake=False):
    r = random.Random(seed)
    img = Image.new("P", (W * S, H * S), 0)
    pal = ['off'] ; idx = {}
    def col(name):
        if name not in idx: idx[name] = len(pal); pal.append(name)
        return idx[name]
    d = ImageDraw.Draw(img)
    def poly(pts, name): d.polygon([(x * S, y * S) for x, y in pts], fill=col(name))
    def ell(cx, cy, rx, ry, name): d.ellipse([(cx - rx) * S, (cy - ry) * S, (cx + rx) * S, (cy + ry) * S], fill=col(name))
    def line(pts, name, w=1.0): d.line([(x * S, y * S) for x, y in pts], fill=col(name), width=int(w * S))
    grid = {}                                   # dot overrides drawn after shapes
    back = {}                                   # behind everything (the glow)
    def put(x, y, name):
        x, y = int(round(x)), int(round(y))
        if 0 <= x < W and 0 <= y < H: grid[(x, y)] = name
    def glyph(ch, x0, y0, name):
        for j, row in enumerate(GLY[ch]):
            for i, v in enumerate(row):
                if v == '#': put(x0 + i, y0 + j, name)

    # ---- pose ----
    lift = -3 if state == 'bass' else 0
    puff = 1.15 if state == 'bell' else 1.0
    bx, by = 47, 30 + lift                       # body centre
    if state == 'peck':   hx, hy = 70, 38 + lift
    elif state == 'bell': hx, hy = 63, 9          # head up, crowing
    elif state == 'sleepy': hx, hy = 57, 18
    else:                 hx, hy = 62, 10 + lift
    # glow (bell): a soft cloud of warm dots
    if state == 'bell' and not bake:
        for y in range(H):
            for x in range(W):
                dd = math.hypot((x - 50) / 34, (y - 24) / 26)
                if dd < 1 and r.random() < (1 - dd) * 0.8: back[(x, y)] = 'glow2' if dd < 0.55 else 'glow'
    # tail: sickle feathers sweeping up and back, iridescent
    tx, ty = bx - 9, by - 2
    sway = {'bass': -3, 'bell': -1}.get(state, 0)
    for k, (h, w2) in enumerate([(26, 9), (21, 7), (16, 6)]):
        pts = []
        for i in range(13):
            t = i / 12
            a = math.pi * (0.95 - 0.85 * t)
            x = tx - w2 * math.cos(a) * 0.9 - 6 * t - k * 2 + sway * t
            y = ty - h * math.sin(a * 0.9) * (1 - 0.15 * t)
            pts.append((x, y))
        pts2 = [(x + 2.2 + 0.5 * k, y + 2.2) for x, y in reversed(pts)]
        poly(pts + pts2, 'tail' if k != 1 else 'tailhi')
    if state != 'sleepy':
        # legs, feet on the piano lid
        ky = 46
        for lx, fx in ((bx - 2, bx - 4), (bx + 5, bx + 7)):
            line([(lx, by + 8 * puff), (lx, by + 12), (fx, ky - 1.5)], 'leg', 0.9)
            line([(fx - 2, ky - 1.2), (fx + 2.5, ky - 1.2)], 'leg', 0.9)
            put(lx - 0.6, by + 12, 'leg')                            # the spur
    # body: a big oval, deep chest forward
    ell(bx, by, 14 * puff, 9.5 * puff, 'body')
    ell(bx + 7, by - 2, 8 * puff, 8 * puff, 'body')                  # the chest
    ell(bx - 1, by + 5, 11, 4.5, 'shade')                            # belly shadow
    # wing: folded, or raised when he bounces
    if state == 'bass':
        poly([(bx - 4, by - 2), (bx + 6, by - 3), (bx - 2, by - 17), (bx - 9, by - 15)], 'wing')
        poly([(bx - 6, by - 14), (bx - 2, by - 17), (bx - 1, by - 13)], 'feather')
    else:
        ell(bx - 1, by + 1, 9, 5, 'wing')
        for i in range(5): line([(bx - 9 + i * 3, by + 2), (bx - 7 + i * 3, by + 5.5)], 'tail', 0.55)
    # neck + hackles (golden), joining body to head
    nb = [(bx + 2, by - 6), (bx + 13, by - 3)]
    poly([nb[0], nb[1], (hx + 3.5, hy + 3.5), (hx - 3.5, hy - 1)], 'hackle')
    for i in range(5): line([(hx - 2 + i, hy + 3), (nb[0][0] + 2 + i * 2, nb[0][1] + 2)], 'body', 0.35)
    poly([nb[0], nb[1], ((nb[0][0] + hx) / 2 + 2, (nb[0][1] + hy) / 2 + 2)], 'body')
    # head
    ell(hx, hy, 4.2, 3.9, 'body')
    if state == 'sleepy':
        # head tucked against the chest, eye shut, comb drooping
        line([(hx + 0.5, hy - 0.3), (hx + 2.3, hy - 0.3)], 'black', 0.5)
        for i, (cx2, cy2) in enumerate([(hx - 2, hy - 3.6), (hx, hy - 4.2), (hx + 2, hy - 3.6)]): ell(cx2 - 0.8, cy2 + 0.4, 1.3, 1.2, 'comb')
        poly([(hx + 3.2, hy + 0.2), (hx + 5, hy + 1.2), (hx + 3.2, hy + 1.8)], 'beak')
        ell(hx + 3, hy + 3, 1, 1.5, 'comb')
        if not bake: glyph('Z', 66, 8, 'white'); glyph('z', 74, 3, 'grey'); glyph('z', 80, 0, 'dark')
    else:
        # comb: a row of red lobes on top
        tilt = -0.25 if state == 'bell' else 0
        for i, dx in enumerate((-2.4, -0.8, 0.8, 2.4)):
            ell(hx + dx + tilt * 4, hy - 3.6 - (1.2 if i in (1, 2) else 0.3), 1.3, 1.6, 'comb')
        ell(hx - 0.5, hy - 2.8, 3, 1, 'combd')
        # beak: closed, open (crow / chirp) or pointing down (peck)
        if state == 'peck':
            poly([(hx + 1.5, hy + 2.5), (hx + 3.5, hy + 2), (hx + 2.4, hy + 6)], 'beak')
        elif state in ('bell', 'bass'):
            poly([(hx + 3, hy - 0.5), (hx + 7, hy - 2.5), (hx + 3.4, hy + 0.4)], 'beak')
            poly([(hx + 3, hy + 0.8), (hx + 6.5, hy + 2.5), (hx + 3.2, hy + 1.8)], 'beak')
        else:
            poly([(hx + 3, hy - 0.6), (hx + 6.4, hy + 0.6), (hx + 3, hy + 1.6)], 'beak')
        # wattle
        ell(hx + 2.6, hy + 3.4 if state != 'peck' else hy + 1.5, 1.1, 1.8, 'comb')
        # eye
        put(hx + 1.2, hy - 0.6, 'eye'); put(hx + 1.2, hy - 1.4, 'shine')
    if bake:
        out = []
        for y in range(H):
            row = []
            for x in range(W):
                name = grid.get((x, y))
                if name is None:
                    v = img.getpixel((int((x + 0.5) * S), int((y + 0.5) * S)))
                    name = pal[v] if v else None
                    if name == 'body' and (x * 7 + y * 3) % 11 == 0: name = 'shade'
                row.append(name)
            out.append(row)
        return out
    # ---- the electric piano ----
    kx0, kx1, ky = 8, 88, 46
    lit = {'peck': 12, 'bass': 2}.get(state)
    for x in range(kx0, kx1):
        put(x, ky - 1, 'grey')
        k = (x - kx0) // 5
        if (x - kx0) % 5 == 4: continue
        for y in range(ky, ky + 9):
            put(x, y, 'orange' if k == lit else ('white' if y > ky + 1 else 'grey'))
    for k in range((kx1 - kx0) // 5 - 1):
        if k % 7 in (0, 1, 3, 4, 5):
            b0 = kx0 + k * 5 + 3
            for x in (b0, b0 + 1, b0 + 2):
                for y in range(ky, ky + 5): put(x, y, 'black' if x != b0 + 1 else 'dark')
    for x in range(kx0 - 2, kx1 + 2):
        for y in (ky + 9, ky + 10): put(x, y, 'dark')
    # extras
    if state == 'idle':
        for x in (66, 71, 75): put(x, ky - 2, 'grey')                # crumbs
    if state in ('peck', 'bell'):
        glyph('N', hx + 6, hy - 10 if state == 'peck' else hy - 2, 'white')
    if state == 'bell':
        glyph('N', hx + 13, hy + 4, 'grey'); glyph('N', hx + 18, hy - 3, 'white')
    if state == 'bass':
        for i in range(10): put(r.uniform(14, 80), r.uniform(2, 30), 'feather')
        for x in range(bx - 8, bx + 10, 2): put(x, ky - 3, 'grey')

    # ---- sample shapes at dot centres, render dots ----
    names = pal
    out = Image.new("RGB", (1080, 676), (0, 0, 0)); dr = ImageDraw.Draw(out)
    P = 1080 / W; rad = P * 0.36
    for y in range(H):
        for x in range(W):
            name = grid.get((x, y))
            if name is None:
                v = img.getpixel((int((x + 0.5) * S), int((y + 0.5) * S)))
                name = names[v] if v else back.get((x, y))
                # a little texture in the feathers
                if name == 'body' and (x * 7 + y * 3) % 11 == 0: name = 'shade'
            c = C[name] if name and name != 'off' else OFF
            px, py = (x + 0.5) * P, (y + 0.5) * P
            dr.ellipse([px - rad, py - rad, px + rad, py + rad], fill=c)
    o = out.resize((540, 338), Image.LANCZOS)
    m = Image.new("L", o.size, 0); ImageDraw.Draw(m).rounded_rectangle([0, 0, 539, 337], 14, fill=255)
    f = Image.new("RGB", o.size, (0, 0, 0)); f.paste(o, (0, 0), m); f.save(f"pollo-{state}.png")

states = ['idle', 'peck', 'bell', 'sleepy', 'bass']
if __name__ == '__main__':
  for s in states: frame(s)
if __name__ == '__main__':
  sheet = Image.new("RGB", (560 * 3, 358 * 2), (40, 40, 40))
  for i, s in enumerate(states): sheet.paste(Image.open(f"pollo-{s}.png"), ((i % 3) * 560, (i // 3) * 358))
  sheet.save("/tmp/pollo-sheet.png")
