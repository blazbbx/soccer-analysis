"""Figure 12.3: how long the plain requests take (p95) as the open chats grow, 1.5 GB heap, without and with the limit.

Data: docs/funkciok/lekerdezesek/chat-kapcsolatok-meres.md. Without the limit: 1000-4000 chats from the 1.5 GB run
(section 4, below Tomcat's cap the two runs are the same), 8000-12 000 from the run with Tomcat's cap lifted (7b), which
crashed at 12 239 open chats. With the limit: the production run (section 7).
Usage: python chart_latency.py <out-dir>
"""
import sys

import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt

plt.rcParams['font.family'] = ['Segoe UI', 'DejaVu Sans']
INK, MUTED, GRID = '#191919', '#6b6b6b', '#e6e6e6'
NO_LIMIT, LIMIT = '#ec4647', '#257de0'

# (open chats, p95 of the plain requests in seconds)
no_limit = [(1000, 0.011), (2000, 0.012), (4000, 0.012), (8000, 0.012), (10000, 0.011), (12000, 8.7)]
limited = [(4000, 0.012), (6553, 0.011), (6553, 0.012)]  # 8000 and 10 000 requested, 6553 open


def th(v, _=None):
    return f'{int(v):,}'.replace(',', ' ')


fig, ax = plt.subplots(figsize=(10, 5.6), dpi=200)
fig.subplots_adjust(left=0.09, right=0.97, top=0.86, bottom=0.12)
for side in ('top', 'right'):
    ax.spines[side].set_visible(False)
for side in ('left', 'bottom'):
    ax.spines[side].set_color('#bdbdbd')
ax.tick_params(colors=MUTED, labelsize=9, length=0)
ax.grid(axis='y', color=GRID, lw=0.8)
ax.set_axisbelow(True)

ax.plot(*zip(*no_limit), color=NO_LIMIT, lw=2.4, zorder=3)
ax.scatter(*zip(*no_limit), s=44, color=NO_LIMIT, edgecolors='white', linewidths=1.5, zorder=4)
ax.plot([0, 6553], [0.012, 0.012], color=LIMIT, lw=5, solid_capstyle='round', zorder=2)
ax.scatter([4000, 6553], [0.012, 0.012], s=60, color=LIMIT, edgecolors='white', linewidths=1.5, zorder=5)
ax.scatter([12239], [10], marker='X', s=150, color=INK, edgecolors='white', linewidths=1.2, zorder=6, clip_on=False)

ax.text(10900, 6.3, 'chatkorlát nélkül\n12 000 chatnél egy kérés\nmár 8,7 s-ig tartott', fontsize=10,
        color=NO_LIMIT, fontweight='bold', ha='right', va='center')
ax.text(12000, 10, 'kb. 12 200 chatnél\nleállt, nincs válasz', fontsize=9.5, color=INK, ha='right', va='top')
ax.text(500, 0.35, 'chatkorláttal végig 12 ms, a korlát 6 553 chatnél megállítja az újakat', fontsize=10,
        color=LIMIT, fontweight='bold', va='bottom')
ax.text(500, 1.1, '10 000 chatig korlát nélkül is 11-12 ms', fontsize=9.5, color=MUTED, va='bottom')

ax.set_xlim(0, 14000)
ax.set_ylim(-0.3, 10)
ax.set_xticks(range(0, 14001, 2000))
ax.xaxis.set_major_formatter(th)
ax.yaxis.set_major_formatter(lambda v, _: f'{v:g} s')
ax.set_xlabel('nyitott chatek száma', color=MUTED, fontsize=10)
ax.set_ylabel('a sima kérések ideje (p95)', color=MUTED, fontsize=10)
fig.text(0.09, 0.93, 'Mennyi ideig tart a többi kérés? (1,5 GB-os heap)', fontsize=15, fontweight='bold', color=INK)

out = sys.argv[1] if len(sys.argv) > 1 else '.'
for ext in ('png', 'svg'):
    fig.savefig(f'{out}/chat-keresido.{ext}', facecolor='white')
