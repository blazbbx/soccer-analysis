import numpy as np
import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
from matplotlib.patches import FancyBboxPatch, Rectangle, Circle
from matplotlib.colors import to_rgb

plt.rcParams['font.family'] = ['Segoe UI', 'DejaVu Sans']
plt.rcParams['hatch.linewidth'] = 1.2

INK, MUTED, TRACK = '#191919', '#6b6b6b', '#ececec'
OK, WARN, BAD, DEAD, LIMIT = '#2f9e5b', '#f0b429', '#e5484d', '#8f1d22', '#2f6fdb'

fig = plt.figure(figsize=(12, 6.2), dpi=200)
ax = fig.add_axes([0, 0, 1, 1])
ax.set_xlim(-3300, 13100)
ax.set_ylim(-1.75, 6.15)
ax.axis('off')

H = 0.56


def fmt(n):
    return f'{n:,}'.replace(',', ' ')


def lane(y, end, color_at, hatch_from=None, hatch_to=None):
    ax.add_patch(FancyBboxPatch((0, y - H / 2), 10000, H, boxstyle='round,pad=0,rounding_size=110',
                                mutation_aspect=H / 900, fc=TRACK, ec='none', zorder=1))
    bar = FancyBboxPatch((0, y - H / 2), end, H, boxstyle='round,pad=0,rounding_size=110',
                         mutation_aspect=H / 900, fc='none', ec='none', zorder=2)
    ax.add_patch(bar)
    xs = np.linspace(0, end, 1200)
    img = np.array([[to_rgb(color_at(x)) if isinstance(color_at(x), str) else color_at(x) for x in xs]])
    im = ax.imshow(img, extent=(0, end, y - H / 2, y + H / 2), aspect='auto', zorder=2, interpolation='bilinear')
    im.set_clip_path(bar)
    if hatch_from is not None:
        r = Rectangle((hatch_from, y - H / 2), hatch_to - hatch_from, H, fc='none', ec=(1, 1, 1, 0.35),
                      hatch='///', lw=0, zorder=3)
        ax.add_patch(r)
        r.set_clip_path(bar)


def mix(a, b, t):
    a, b = np.array(to_rgb(a)), np.array(to_rgb(b))
    return tuple(a + (b - a) * min(max(t, 0), 1))


def inside(x, y, s, color='white', size=10.5, weight='bold'):
    ax.text(x, y, s, ha='center', va='center', color=color, fontsize=size, fontweight=weight, zorder=5)


def limit_line(x, y, label):
    ax.plot([x, x], [y - H / 2 - 0.08, y + H / 2 + 0.2], color=INK, lw=1.6, zorder=6, solid_capstyle='round')
    ax.text(x, y + H / 2 + 0.26, label, ha='center', va='bottom', fontsize=9.5, fontweight='bold', color=INK, zorder=6)


def badge(y, text, sub, color):
    ax.add_patch(FancyBboxPatch((10350, y - 0.3), 2550, 0.6, boxstyle='round,pad=0,rounding_size=120',
                                mutation_aspect=0.6 / 1100, fc=color, ec='none', zorder=4))
    ax.text(11625, y + 0.07, text, ha='center', va='center', color='white', fontsize=11.5, fontweight='bold', zorder=5)
    ax.text(11625, y - 0.16, sub, ha='center', va='center', color='white', fontsize=8.5, zorder=5)


def lane_label(y, top, sub):
    ax.text(-250, y + 0.09, top, ha='right', va='center', fontsize=12, fontweight='bold', color=INK)
    ax.text(-250, y - 0.17, sub, ha='right', va='center', fontsize=9, color=MUTED)


# Title
ax.text(-3100, 5.85, 'Mi történik, ahogy nő a nyitott chatek száma?', fontsize=17, fontweight='bold', color=INK, va='top')
ax.text(-3100, 5.38, 'Négy beállítás ugyanazon a 2 GB-os, 4 magos szerveren. A sáv színe a háttérrendszer állapota.',
        fontsize=10.5, color=MUTED, va='top')

# Group headers
for y, text, col in [(4.72, 'KORLÁT NÉLKÜL', BAD), (2.12, 'KORLÁTTAL', OK)]:
    ax.text(-3100, y, text, fontsize=10, fontweight='bold', color=col, va='center')
    ax.plot([-1300, 12900], [y, y], color='#d8d8d8', lw=0.8, zorder=0)

yA, yB, yC, yD = 4.0, 2.95, 1.4, 0.35

# A: 512 MB, no limit
lane(yA, 4000, lambda x: OK if x < 3671 else DEAD, 3671, 4000)
lane_label(yA, '512 MB memória', 'alapbeállítás')
inside(1835, yA, 'rendben, üzenet 7 ms alatt')
ax.scatter([3671], [yA], s=420, c=DEAD, edgecolors='white', linewidths=2, zorder=7)
ax.text(3671, yA, '!', ha='center', va='center', color='white', fontsize=12, fontweight='bold', zorder=8)
ax.text(3671, yA + H / 2 + 0.26, '3671 chatnél elfogy a memória', ha='center', va='bottom', fontsize=9.5,
        fontweight='bold', color=DEAD)
ax.text(4250, yA, 'a háttérrendszer leáll, minden kérés elbukik', ha='left', va='center', fontsize=10,
        fontweight='bold', color=DEAD, style='italic')
badge(yA, 'LEÁLLT', 'újraindítás kell', DEAD)


# B: 1.5 GB, no limit
def colB(x):
    if x < 4000:
        return to_rgb(OK)
    if x < 8000:
        return mix(OK, WARN, (x - 4000) / 4000)
    return mix(WARN, BAD, (x - 8000) / 1500)


lane(yB, 10000, colB)
lane_label(yB, '1,5 GB memória', 'MaxRAMPercentage=75')
inside(2000, yB, 'rendben, üzenet 7 ms alatt')
inside(6700, yB, 'üzenetküldés 5 s', color=INK)
inside(9150, yB, '31% elbukik', size=10)
for x in (4000, 8000):
    ax.scatter([x], [yB], s=34, c='white', edgecolors=INK, linewidths=1.2, zorder=7)
ax.text(8000, yB + H / 2 + 0.26, 'elfogynak a Tomcat kapcsolatai (8192)', ha='center', va='bottom', fontsize=9.5,
        fontweight='bold', color='#a33236')
badge(yB, 'MEGBÉNULT', 'a kérések 31%-a elbukik', BAD)

# C: 512 MB, with limit
lane(yC, 4000, lambda x: OK if x < 2184 else LIMIT, 2184, 4000)
lane_label(yC, '512 MB memória', 'korláttal')
inside(1092, yC, 'rendben')
inside(3092, yC, '503, majd újra', size=9.5)
limit_line(2184, yC, 'korlát 2184')
badge(yC, '0 HIBA', 'üzenet 7 ms alatt', OK)

# D: 1.5 GB, with limit
lane(yD, 10000, lambda x: OK if x < 6553 else LIMIT, 6553, 10000)
lane_label(yD, '1,5 GB memória', 'korláttal, éles beállítás')
inside(3276, yD, 'rendben, üzenet 7 ms alatt')
inside(8276, yD, 'a többi 503-at kap, majd újra próbál', size=9)
limit_line(6553, yD, 'korlát 6553')
badge(yD, '0 HIBA', 'üzenet 7 ms alatt', OK)

# Axis
ya = -0.25
ax.plot([0, 10000], [ya, ya], color='#bdbdbd', lw=0.8)
for t in range(0, 10001, 2000):
    ax.plot([t, t], [ya, ya - 0.07], color='#bdbdbd', lw=0.8)
    ax.text(t, ya - 0.13, fmt(t), ha='center', va='top', fontsize=9, color=MUTED)
ax.text(5000, ya - 0.47, 'kért nyitott chatkapcsolatok száma', ha='center', va='top', fontsize=9.5, color=MUTED)
ax.text(4100, yC - 0.02, '512 MB-nál 4000-ig mérve', ha='left', va='center', fontsize=8.5, color='#9a9a9a', style='italic')

# Legend
items = [(OK, None, 'rendben'), (WARN, None, 'lassul'), (BAD, None, 'elbukó kérések'), (DEAD, '///', 'leállás'),
         (LIMIT, '///', 'korlát, a chat várakozik (503)')]
lx = -3100
for col, hatch, text in items:
    ax.add_patch(FancyBboxPatch((lx, -1.47), 360, 0.22, boxstyle='round,pad=0,rounding_size=60',
                                mutation_aspect=0.22 / 600, fc=col, ec=(1, 1, 1, 0.4) if hatch else 'none',
                                hatch=hatch, lw=0))
    ax.text(lx + 480, -1.36, text, va='center', fontsize=9.5, color=INK)
    lx += 480 + len(text) * 92 + 380

for ext in ('png', 'svg'):
    fig.savefig(f'chat-kimenetek.{ext}', facecolor='white')
