import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
from matplotlib.lines import Line2D
from matplotlib.ticker import FuncFormatter

# Data: docs/funkciok/lekerdezesek/meresek-2026-12-05/sse
# failed % = k6 probe http_req_failed (summary-sse-step-N.json), open = sse_hold step-N.json counts.open
plt.rcParams['font.family'] = ['Segoe UI', 'DejaVu Sans']
INK, MUTED, GRID = '#191919', '#6b6b6b', '#e6e6e6'
SMALL, BIG, DEAD = '#e8743b', '#257de0', '#8f1d22'   # 512 MB, 1.5 GB, crash

# (x, y, measured?)  the 3671 points are the crash, the 2184 and 6553 points the limit's knee
fail = {
    'A': [(0, 0, 1), (1000, 0, 1), (2000, 0, 1), (3671, 0, 0), (3671, 100, 0), (4000, 100, 1), (8000, 100, 1), (10000, 100, 1)],
    'B': [(0, 0, 1), (1000, 0, 1), (2000, 0, 1), (4000, 0, 1), (8000, 0.12, 1), (10000, 31.15, 1)],
    'C': [(0, 0, 1), (2000, 0, 1), (4000, 0, 1)],
    'D': [(0, 0, 1), (4000, 0, 1), (8000, 0, 1), (10000, 0, 1)],
}
opened = {
    'A': [(0, 0, 1), (1000, 1000, 1), (2000, 2000, 1), (3671, 3671, 0)],
    'B': [(0, 0, 1), (1000, 1000, 1), (2000, 2000, 1), (4000, 4000, 1), (8000, 8000, 1), (10000, 8175, 1)],
    'C': [(0, 0, 1), (2000, 2000, 1), (2184, 2184, 0), (4000, 2184, 1)],
    'D': [(0, 0, 1), (4000, 4000, 1), (6553, 6553, 0), (8000, 6553, 1), (10000, 6553, 1)],
}
style = {
    'A': dict(color=SMALL, ls=(0, (5, 3))),
    'B': dict(color=BIG, ls=(0, (5, 3))),
    'C': dict(color=SMALL, ls='-'),
    'D': dict(color=BIG, ls='-'),
}


def th(v, _=None):
    return f'{int(v):,}'.replace(',', ' ')


def draw(ax, data, order):
    for k in order:
        pts = data[k]
        ax.plot([p[0] for p in pts], [p[1] for p in pts], lw=2.4, solid_capstyle='round', zorder=3, **style[k])
        m = [p for p in pts if p[2]]
        ax.scatter([p[0] for p in m], [p[1] for p in m], s=30, color=style[k]['color'],
                   edgecolors='white', linewidths=1.5, zorder=4)


fig, (ax1, ax2) = plt.subplots(1, 2, figsize=(12.5, 5.6), dpi=200)
fig.subplots_adjust(left=0.06, right=0.86, top=0.78, bottom=0.2, wspace=0.42)

for ax in (ax1, ax2):
    for s in ('top', 'right'):
        ax.spines[s].set_visible(False)
    for s in ('left', 'bottom'):
        ax.spines[s].set_color('#bdbdbd')
    ax.tick_params(colors=MUTED, labelsize=9, length=0)
    ax.grid(axis='y', color=GRID, lw=0.8)
    ax.set_axisbelow(True)
    ax.set_xlim(0, 10300)
    ax.set_xticks(range(0, 10001, 2000))
    ax.xaxis.set_major_formatter(FuncFormatter(th))
    ax.set_xlabel('kért chatkapcsolatok száma', color=MUTED, fontsize=9.5)

# Left: failed plain requests
draw(ax1, fail, ('D', 'C', 'B', 'A'))
ax1.set_ylim(-4, 108)
ax1.yaxis.set_major_formatter(FuncFormatter(lambda v, _: f'{int(v)}%'))
ax1.set_title('Elbukott sima kérések', loc='left', fontsize=12.5, fontweight='bold', color=INK, pad=12)
ax1.scatter([3671], [100], marker='X', s=120, color=DEAD, edgecolors='white', linewidths=1.2, zorder=6)
ax1.annotate('3671 chatnél elfogy a memória,\na háttérrendszer leáll', xy=(3800, 98), xytext=(4500, 78),
             fontsize=9, color=DEAD, fontweight='bold', arrowprops=dict(arrowstyle='-|>', color=DEAD, lw=1))
ax1.annotate('elfogynak a Tomcat\nkapcsolatai, 31% elbukik', xy=(9900, 31.5), xytext=(5600, 44),
             fontsize=9, color=INK, arrowprops=dict(arrowstyle='-|>', color=MUTED, lw=1))
ax1.text(4100, 4, 'korláttal mindkét memóriával\nvégig 0%', ha='left', va='bottom', fontsize=9, color=INK,
         fontweight='bold')

# Right: chats actually open
ax2.plot([0, 10000], [0, 10000], color='#c4c4c4', lw=1, ls=':', zorder=1)
ax2.text(1350, 3250, 'ennyit kértek', fontsize=8.5, color=MUTED, rotation=36, ha='center', va='center')
draw(ax2, opened, ('D', 'B', 'C', 'A'))
ax2.scatter([3671], [3671], marker='X', s=120, color=DEAD, edgecolors='white', linewidths=1.2, zorder=6)
ax2.text(3671 + 250, 3671 - 350, 'leállt', fontsize=9, color=DEAD, fontweight='bold', va='top')
ax2.set_ylim(-200, 10500)
ax2.set_yticks(range(0, 10001, 2000))
ax2.yaxis.set_major_formatter(FuncFormatter(th))
ax2.set_title('Ténylegesen nyitott chatek', loc='left', fontsize=12.5, fontweight='bold', color=INK, pad=12)
ax2.text(10150, 8175, 'a Tomcat fala\n(8192 kapcsolat)', va='center', fontsize=9, color=INK)
ax2.text(10150, 6553, 'korlát 6553', va='center', fontsize=9, color=INK, fontweight='bold')
ax2.text(4150, 2184, 'korlát 2184', va='center', fontsize=9, color=INK, fontweight='bold')

# Header and legend
fig.text(0.06, 0.95, 'A nyitott chatkapcsolatok hatása a háttérrendszerre', fontsize=16, fontweight='bold', color=INK)
fig.text(0.06, 0.895, 'Ugyanaz a 2 GB-os, 4 magos szerver. Közben 200 felhasználó sima oldalakat tölt be.',
         fontsize=10, color=MUTED)
x = 0.06
for k, text in [('A', '512 MB, korlát nélkül'), ('B', '1,5 GB, korlát nélkül'),
                ('C', '512 MB, korláttal'), ('D', '1,5 GB, korláttal')]:
    fig.add_artist(Line2D([x, x + 0.03], [0.055, 0.055], lw=2.6, transform=fig.transFigure, **style[k]))
    fig.text(x + 0.037, 0.055, text, va='center', fontsize=9.5, color=INK)
    x += 0.19

for ext in ('png', 'svg'):
    fig.savefig(f'chat-vonalak.{ext}', facecolor='white')
