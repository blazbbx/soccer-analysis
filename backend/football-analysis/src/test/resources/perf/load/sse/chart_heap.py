"""Figure 12.2: the heap the open team chats take, where each heap fills up without the chat limit, and where the
chat limit stops new chats.

Measured heap after GC at 0-3000 chats (meresek-2026-12-05/sse/2-memoria-pillanatkepek). Crashes without the limit:
3671 (512 MB) and about 12 200 (1.5 GB, with Tomcat's connection cap lifted). The limit lets chats fill half the heap:
2184 at 512 MB and 6553 at 1.5 GB, both measured with no failed request. Usage: python chart_heap.py <out-dir>
"""
import sys

import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
from matplotlib.ticker import FuncFormatter

plt.rcParams['font.family'] = ['Segoe UI', 'DejaVu Sans']
INK, MUTED, GRID = '#191919', '#6b6b6b', '#e6e6e6'
HEAP, SMALL, BIG = '#257de0', '#d28e05', '#ec4647'

BASE_MB, PER_CHAT_MB = 77, 120 / 1024
measured = [(0, 77), (1000, 196), (2000, 319), (3000, 432)]
heaps = [(512, SMALL, '512 MB-os heap', 2184), (1536, BIG, '1,5 GB-os heap', 6553)]


def used(n):
    return BASE_MB + n * PER_CHAT_MB


def th(v, _=None):
    return f'{int(v):,}'.replace(',', ' ')


fig, ax = plt.subplots(figsize=(10, 5.6), dpi=200)
fig.subplots_adjust(left=0.09, right=0.8, top=0.86, bottom=0.12)
for side in ('top', 'right'):
    ax.spines[side].set_visible(False)
for side in ('left', 'bottom'):
    ax.spines[side].set_color('#bdbdbd')
ax.tick_params(colors=MUTED, labelsize=9, length=0)
ax.grid(axis='y', color=GRID, lw=0.8)
ax.set_axisbelow(True)

ax.plot([0, 14000], [used(0), used(14000)], color=HEAP, lw=2.4, zorder=3)
ax.scatter(*zip(*measured), s=46, color=HEAP, edgecolors='white', linewidths=1.6, zorder=4)
ax.text(14250, used(14000), 'foglalt heap\n77 MB + 120 KB\nchatenként', va='center', fontsize=9.5, color=INK)

for size, col, label, limit in heaps:
    ax.axhline(size, color=col, lw=2, zorder=2)
    ax.text(14250, size, label, va='center', fontsize=10, color=INK, fontweight='bold')
    # without the limit: the heap fills up and the server stops
    x = (size - BASE_MB) / PER_CHAT_MB
    ax.scatter([x], [size], marker='X', s=170, color=col, edgecolors='white', linewidths=1.5, zorder=6)
    # with the limit: new chats stop at half the heap
    ax.plot([limit, limit], [0, used(limit)], color=col, lw=1.2, ls=(0, (3, 3)), zorder=1)
    ax.scatter([limit], [used(limit)], s=90, color='white', edgecolors=col, linewidths=2.4, zorder=6)

ax.text(3671 - 200, 512 + 60, 'chatkorlát nélkül\nleállt 3 671 chatnél', ha='right', va='bottom', fontsize=9.5,
        color=INK)
ax.text(2184 + 250, used(2184) - 40, 'chatkorlát\n2 184 chat', ha='left', va='top', fontsize=9.5, color=INK,
        fontweight='bold')
ax.text(12450 - 250, 1536 + 60, 'chatkorlát nélkül\nleállt kb. 12 200 chatnél', ha='right', va='bottom',
        fontsize=9.5, color=INK)
ax.text(6553 + 250, used(6553) - 40, 'chatkorlát\n6 553 chat', ha='left', va='top', fontsize=9.5, color=INK,
        fontweight='bold')

ax.set_xlim(0, 14000)
ax.set_ylim(0, 1800)
ax.set_xticks(range(0, 14001, 2000))
ax.xaxis.set_major_formatter(FuncFormatter(th))
ax.yaxis.set_major_formatter(FuncFormatter(th))
ax.set_xlabel('nyitott chatkapcsolatok száma', color=MUTED, fontsize=10)
ax.set_ylabel('memória (MB)', color=MUTED, fontsize=10)
fig.text(0.09, 0.93, 'Mikor telik meg a heap, és hol állít meg a chatkorlát?', fontsize=15, fontweight='bold',
         color=INK)

out = sys.argv[1] if len(sys.argv) > 1 else '.'
for ext in ('png', 'svg'):
    fig.savefig(f'{out}/heap-chatek.{ext}', facecolor='white')
