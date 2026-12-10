"""Figure 12.1: the median response time of the load test before and after the club members fix.

Numbers from meresek-2026-12-05/futas-2 (before) and futas-3-javitas-utan (after), summary-vus*.json.
Usage: python chart_load.py <out-dir>
"""
import sys

import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt

plt.rcParams['font.family'] = ['Segoe UI', 'DejaVu Sans']
INK, MUTED, GRID = '#191919', '#6b6b6b', '#e6e6e6'
BEFORE, AFTER = '#d28e05', '#257de0'

VUS = [25, 50, 100, 200, 400, 800, 1600, 3200]
X = range(len(VUS))
median = {'before': [4.9, 4.7, 4.3, 3.9, 3.8, 3.9, 5.5, 948.8], 'after': [6.5, 5.7, 5.1, 4.7, 4.5, 4.6, 5.6, 239.2]}


def th(v):
    return f'{int(round(v)):,}'.replace(',', ' ')


def frame(title, ylabel):
    fig, ax = plt.subplots(figsize=(10, 5.6), dpi=200)
    fig.subplots_adjust(left=0.1, right=0.8, top=0.86, bottom=0.12)
    for side in ('top', 'right'):
        ax.spines[side].set_visible(False)
    for side in ('left', 'bottom'):
        ax.spines[side].set_color('#bdbdbd')
    ax.tick_params(colors=MUTED, labelsize=9, length=0)
    ax.grid(axis='y', color=GRID, lw=0.8)
    ax.set_axisbelow(True)
    ax.set_xticks(list(X))
    ax.set_xticklabels([th(v) for v in VUS])
    ax.set_xlim(-0.3, len(VUS) - 0.7)
    ax.set_xlabel('egyidejű virtuális felhasználók', color=MUTED, fontsize=10)
    ax.set_ylabel(ylabel, color=MUTED, fontsize=10)
    ax.yaxis.set_major_formatter(lambda v, _: th(v))
    fig.text(0.1, 0.93, title, fontsize=15, fontweight='bold', color=INK)
    return fig, ax


def lines(ax, data):
    for key, col in (('before', BEFORE), ('after', AFTER)):
        ax.plot(list(X), data[key], color=col, lw=2.4, zorder=3)
        ax.scatter(list(X), data[key], s=46, color=col, edgecolors='white', linewidths=1.6, zorder=4)


def end_labels(ax, data, unit, dy=(0, 0)):
    last = len(VUS) - 1
    for (key, name), off in zip((('before', 'javítás előtt'), ('after', 'javítás után')), dy):
        ax.text(last + 0.2, data[key][-1] + off, f'{name}\n{th(data[key][-1])} {unit}', va='center', fontsize=10,
                color=INK, fontweight='bold')


out = sys.argv[1] if len(sys.argv) > 1 else '.'

# 12.1 median response time
fig, ax = frame('Mennyi ideig tart egy kérés?', 'a válaszidő mediánja (ms)')
lines(ax, median)
ax.set_ylim(0, 1050)
end_labels(ax, median, 'ms')
ax.text(3, 60, '1 600 felhasználóig mindkét esetben 4-7 ms', ha='center', va='bottom', fontsize=9.5, color=MUTED)
for ext in ('png', 'svg'):
    fig.savefig(f'{out}/terheles-valaszido.{ext}', facecolor='white')
