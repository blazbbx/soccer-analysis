"""The figure of the open team chat measurement: cause (memory) on top, consequence (failed requests) below.

Colour is the heap (blue 512 MB, orange 1.5 GB), line style the chat limit (dashed without, solid with), so the
four runs need two hues. Usage: python chart_sse.py <out-dir> (writes sse-chat-limit.png and .svg).
"""
import sys
from pathlib import Path

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.lines import Line2D

OUT = Path(sys.argv[1] if len(sys.argv) > 1 else ".")

TEXT, TEXT2, GRID, NEUTRAL = "#191919", "#666666", "#e6e6e6", "#8c8c8c"
SMALL, BIG = "#257de0", "#f47230"          # categorical slots 1-2: heap 512 MB, heap 1.5 GB

# Measured (jcmd GC.class_histogram after a full GC): heap in use by open chats.
HEAP_X = [0, 1000, 2000, 3000]
HEAP_Y = [77, 196, 319, 432]
PER_CHAT_MB = 0.1172                        # 120 KB
HEAP_SMALL, HEAP_BIG = 512, 1536
CRASH = 3671                                # open chats when the 512 MB heap ran out
LIMIT_SMALL, LIMIT_BIG = 2184, 6553         # derived limits (half the heap)
TOMCAT = 8192

# Failed requests of the probe load (200 virtual users, 1 min) per step, in percent.
RUNS = [
    # label, colour, dashed, x, y
    ("512 MB heap, korlát nélkül", SMALL, True, [0, 1000, 2000, CRASH, CRASH, 4000, 8000, 10000], [0, 0, 0, 0, 100, 100, 100, 100]),
    ("1,5 GB heap, korlát nélkül", BIG, True, [0, 1000, 2000, 4000, 8000, 10000], [0, 0, 0, 0, 0.12, 31.2]),
    ("512 MB heap, korláttal", SMALL, False, None, None),   # filled from the 25% verification run
    ("1,5 GB heap, korláttal", BIG, False, [0, 4000, 8000, 10000], [0, 0, 0, 0]),
]
if len(sys.argv) > 3:
    RUNS[2] = (RUNS[2][0], SMALL, False, [int(v) for v in sys.argv[2].split(",")], [float(v) for v in sys.argv[3].split(",")])

plt.rcParams.update({
    "font.family": "DejaVu Sans", "font.size": 9, "text.color": TEXT, "axes.labelcolor": TEXT2,
    "xtick.color": TEXT2, "ytick.color": TEXT2, "axes.edgecolor": NEUTRAL, "axes.linewidth": 0.8,
})
fig, (top, bottom) = plt.subplots(2, 1, figsize=(7.2, 6.4), sharex=True, gridspec_kw={"height_ratios": [1.25, 1], "hspace": 0.12})
for ax in (top, bottom):
    ax.grid(axis="y", color=GRID, linewidth=0.8)
    ax.set_axisbelow(True)
    for side in ("top", "right"):
        ax.spines[side].set_visible(False)
    # Tomcat's connection limit: past it no new connection is accepted.
    ax.axvspan(TOMCAT, 10400, facecolor="#f4f4f4", hatch="////", edgecolor="#d9d9d9", linewidth=0)
    ax.axvline(TOMCAT, color=NEUTRAL, linewidth=1)
    # The crash of the 512 MB heap, through both panels: the cause above, the consequence below.
    ax.axvline(CRASH, color=TEXT2, linewidth=0.8, linestyle=(0, (1, 2)))

# --- Top: the cause ---------------------------------------------------------------------------------------------
xs = list(range(3000, 10401, 100))
top.plot(xs, [HEAP_Y[0] + PER_CHAT_MB * x for x in xs], color=TEXT, linewidth=1.5, linestyle=(0, (1, 2)))
top.plot(HEAP_X, HEAP_Y, color=TEXT, linewidth=2, marker="o", markersize=5, markeredgecolor="white", markeredgewidth=1.5)
top.text(4600, 1120, "memóriaigény, 120 KB / chat\n(3000 chatig mért, utána becsült)", ha="left", va="bottom", fontsize=8, color=TEXT)

for heap, colour, label in ((HEAP_SMALL, SMALL, "512 MB heap (alapbeállítás)"), (HEAP_BIG, BIG, "1,5 GB heap (75%)")):
    top.axhline(heap, color=colour, linewidth=2)
    top.text(150, heap + 25, label, color=TEXT, fontsize=8, va="bottom")

top.plot([CRASH], [HEAP_SMALL], marker="X", markersize=11, color=TEXT, markeredgecolor="white", markeredgewidth=1.5, zorder=5)
top.annotate("leállás\n3671 chat", (CRASH, HEAP_SMALL), xytext=(CRASH + 250, HEAP_SMALL - 230), fontsize=8,
             arrowprops={"arrowstyle": "-", "color": TEXT2, "linewidth": 0.8})
for limit, heap, colour in ((LIMIT_SMALL, HEAP_SMALL, SMALL), (LIMIT_BIG, HEAP_BIG, BIG)):
    y = HEAP_Y[0] + PER_CHAT_MB * limit
    top.plot([limit, limit], [0, y], color=colour, linewidth=1, linestyle=(0, (4, 3)))
    top.plot([limit], [y], marker="o", markersize=8, color=colour, markeredgecolor="white", markeredgewidth=2, zorder=5)
    top.text(limit + 120, y - 95, f"korlát\n{limit} chat", fontsize=8, color=TEXT)
top.text(TOMCAT + 110, 1720, "Tomcat\nkapcsolatkorlát\n8192", fontsize=8, color=TEXT, va="top")

top.set_ylim(0, 1800)
top.set_ylabel("Foglalt memória (MB)")
top.set_title("Az ok: minden nyitott chat kb. 120 KB memóriát foglal", loc="left", fontsize=10, color=TEXT, pad=8)

# --- Bottom: the consequence --------------------------------------------------------------------------------------
handles = []
for label, colour, dashed, x, y in RUNS:
    if x is None:
        continue
    style = (0, (5, 3)) if dashed else "-"
    marker = "o" if colour == SMALL else "s"
    marks = [i for i, v in enumerate(x) if v != CRASH]   # the crash point is not a measurement
    # At 0 the runs lie on each other: the limited ones on top, the small heap's markers smaller, inside the squares.
    on_top = 3 if dashed else (5 if colour == SMALL else 4)
    size = 4.5 if (colour == SMALL and not dashed) else 6
    bottom.plot(x, y, color=colour, linewidth=2, linestyle=style, marker=marker, markersize=size, markevery=marks,
                markerfacecolor="white" if dashed else colour, markeredgecolor=colour, markeredgewidth=1.5, zorder=on_top)
    handles.append(Line2D([], [], color=colour, linewidth=2, linestyle=style, marker=marker, markersize=6,
                          markerfacecolor="white" if dashed else colour, markeredgecolor=colour, label=label))
bottom.text(4100, 92, "leállt 3671 chatnél", fontsize=8, color=TEXT, va="top")
bottom.text(10000, 31.2 + 5, "31%", fontsize=8, color=TEXT, ha="center")
bottom.text(9950, 4, "korláttal 0%", fontsize=8, color=TEXT, ha="right")

bottom.set_ylim(-4, 108)
bottom.set_yticks([0, 25, 50, 75, 100])
bottom.set_ylabel("Elbukott sima kérések (%)")
bottom.set_xlim(0, 10400)
bottom.set_xticks([0, 1000, 2000, 4000, 6000, 8000, 10000])
bottom.set_xticklabels(["0", "1000", "2000", "4000", "6000", "8000", "10 000"])
bottom.set_xlabel("Nyitott chatkapcsolatok száma")
bottom.set_title("A következmény: korlát nélkül leáll vagy megbénul, korláttal nem", loc="left", fontsize=10, color=TEXT, pad=8)
bottom.legend(handles=handles, loc="center left", bbox_to_anchor=(0.0, 0.42), frameon=True, facecolor="white", edgecolor="none",
              framealpha=1, fontsize=8, handlelength=3.2)

for ext in ("png", "svg"):
    fig.savefig(OUT / f"sse-chat-limit.{ext}", dpi=300 if ext == "png" else None, bbox_inches="tight", facecolor="white")
print("wrote", OUT / "sse-chat-limit.png")
