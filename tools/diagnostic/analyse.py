#!/usr/bin/env python3
"""
Analyse une session enregistrée par record.sh et produit un rapport HTML : une seule ligne
de temps qui croise
  - ce que la matrice affiche vraiment (images envoyées au service Glyph de Nothing, et quelle
    « lumière » Nothing laisse visible : notre jouet ou une animation système) ;
  - la position physique du téléphone (accéléromètre) ;
  - ce que l'appli croit (entrées suivies par les règles) et la règle qui a la main ;
  - la liste des règles et des jouets actifs ;
  - les événements Nothing (Flip to Glyph, recharge, (dé)connexion du jouet, écran).
Puis signale les incohérences.

    python3 tools/diagnostic/analyse.py <dossier de session> [rapport.html]
"""
import html
import json
import math
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path

OUR_LIGHT = 121
LIGHT_NAMES = {OUR_LIGHT: "GlyphWorks perso", 108: "Nothing : Flip to Glyph", 115: "Nothing : batterie / charge"}
ROWS = [5, 9, 11, 11, 13, 13, 13, 13, 13, 11, 11, 9, 5]  # les 137 points de la matrice 13×13
FACE_DOWN_Z, FACE_UP_Z = -7.5, 7.5
SETTLE_S = 5.0

LINE = re.compile(r"^(\d\d-\d\d) (\d\d):(\d\d):(\d\d)\.(\d{3})\s+\d+\s+\d+\s+(\w)\s+(.*?):\s(.*)$")


def seconds(h, m, s, ms):
    return int(h) * 3600 + int(m) * 60 + int(s) + int(ms) / 1000


def clock(t):
    h = int(t // 3600); m = int(t % 3600 // 60); s = t % 60
    return f"{h:02d}:{m:02d}:{s:06.3f}"


@dataclass
class Event:
    t: float
    kind: str      # phys, app, rule, rules, toy, nothing, matrix, screen, frame
    text: str
    frame: list | None = None
    light: int | None = None


@dataclass
class Session:
    events: list = field(default_factory=list)
    accel: list = field(default_factory=list)          # (t, z)
    frames: dict = field(default_factory=dict)         # light -> [(t, values)]
    selected: list = field(default_factory=list)       # (t, light) — lumière visible
    app_face: list = field(default_factory=list)       # (t, True/False/None)
    matrix_source: list = field(default_factory=list)  # (t, name)
    rule_lists: list = field(default_factory=list)     # (t, [rules])
    revisions: list = field(default_factory=list)
    base: list = field(default_factory=list)           # (t, jouet de base choisi)
    start: float = 0
    end: float = 0


def parse_rule_list(text):
    rules = []
    for part in text.split(" | "):
        m = re.match(r"(\d+):(ON|off):(\w+)->([^:(]+)(?:\(([^)]*)\))?:id=(\w+)", part.strip())
        if m:
            rules.append(dict(pos=int(m[1]), on=m[2] == "ON", trigger=m[3], show=m[4], extra=m[5] or "", id=m[6]))
    return rules


def rules_from_prefs(path):
    if not path.exists():
        return []
    x = path.read_text(errors="replace")
    m = re.search(r'<string name="simpleRules">(.*?)</string>', x, re.S)
    if not m:
        return []
    out = []
    for i, r in enumerate(json.loads(html.unescape(m.group(1)))):
        out.append(dict(pos=i + 1, on=bool(r.get("enabled", True)), trigger=r.get("trigger"), show=r.get("show"),
                        extra="", id=r.get("id")))
    return out


def toys_from_prefs(path):
    if not path.exists():
        return []
    return re.findall(r'name="screen_enabled_(\w+)" value="true"', path.read_text(errors="replace"))


def parse(folder: Path) -> Session:
    s = Session()
    first = True
    for raw in (folder / "logcat.txt").read_text(errors="replace").splitlines():
        m = LINE.match(raw)
        if not m:
            continue
        t = seconds(*m.group(2, 3, 4, 5)); tag = m.group(7).strip(); msg = m.group(8)
        if first:
            s.start = t; first = False
        s.end = t
        if "accel_sample" in msg:
            v = re.search(r"value = \[([^,]+), ([^,]+), ([^\]]+)\]", msg)
            if v:
                s.accel.append((t, float(v.group(3))))
        elif tag == "GlyphWorks":
            body = msg
            if body.startswith("[Inputs]"):
                s.events.append(Event(t, "app", body[9:]))
                fm = re.match(r"\[Inputs\] orientation\.faceDown = (.*)", body)
                if fm:
                    val = fm.group(1)
                    s.app_face.append((t, True if "true" in val else False if "false" in val else None))
            elif body.startswith("[Rules] matrix ->"):
                name = body.split("->", 1)[1].strip()
                s.matrix_source.append((t, name.split(" ")[0]))
                s.events.append(Event(t, "rule", "matrice ← " + name))
            elif body.startswith("[RuleList]"):
                lst = parse_rule_list(body[11:])
                s.rule_lists.append((t, lst))
                s.events.append(Event(t, "rules", "règles : " + describe_rules(lst)))
            elif body.startswith("[Toys]") or body.startswith("[Screens] select"):
                s.events.append(Event(t, "toy", body))
                sel = re.match(r"\[Screens\] select '(\w+)'", body)
                if sel:
                    s.base.append((t, sel.group(1)))
            elif "onBind" in body or "onUnbind" in body or "[Arbiter]" in body:
                s.events.append(Event(t, "nothing", "jouet " + ("connecté par Nothing" if "onBind" in body else "déconnecté par Nothing" if "onUnbind" in body else body)))
            elif "pipelineLibraryRevision changed" in body:
                s.revisions.append(t)
        elif "setLightFrame[" in msg:
            fm = re.search(r"setLightFrame\[(\d+)\] frameColors\[137\] \[([^\]]*)\]", msg)
            if fm:
                light = int(fm.group(1)); vals = [int(x) for x in fm.group(2).split(",") if x.strip()]
                s.frames.setdefault(light, []).append((t, vals))
        elif "invalidateLightStates selected id:" in msg:
            sm = re.search(r"selected id:(-?\d+)", msg)
            if sm:
                light = int(sm.group(1))
                if not s.selected or s.selected[-1][1] != light:
                    s.selected.append((t, light))
                    s.events.append(Event(t, "matrix", f"lumière visible : {LIGHT_NAMES.get(light, light)}", light=light))
        elif "onFlip()" in msg:
            s.events.append(Event(t, "nothing", "système : " + msg.strip()))
        elif "flipToGlyph FLIP_TO_GLYPH" in msg:
            s.events.append(Event(t, "nothing", "Nothing lance « Flip to Glyph »"))
        elif "notifyScreenState mScreenOn" in msg:
            s.events.append(Event(t, "screen", "écran " + ("allumé" if "true" in msg else "éteint")))
        elif "ActivityManager" in tag and ("FATAL" in msg or "ANR in" in msg) and "glyphworks" in msg:
            s.events.append(Event(t, "nothing", "⚠ " + msg))
        elif tag == "AndroidRuntime" and "FATAL" in msg:
            s.events.append(Event(t, "nothing", "⚠ plantage : " + msg))
    return s


def describe_rules(rules):
    on = [f"{r['pos']}. {r['trigger']}→{r['show']}" for r in rules if r["on"]]
    return ", ".join(on) if on else "aucune active"


def physical_face(s: Session):
    """Retourné physiquement : z sous -7.5 (écran vers le bas), avec la même hystérésis que l'appli."""
    state = None; out = []
    for t, z in s.accel:
        new = True if z < FACE_DOWN_Z else False if (z > FACE_UP_Z or abs(z) < 6) else state
        if new != state:
            out.append((t, new)); state = new
    return out


def value_at(series, t, default=None):
    v = default
    for ts, val in series:
        if ts > t:
            break
        v = val
    return v


def intervals(series, value, end):
    out = []; start = None
    for t, v in series:
        if v == value and start is None:
            start = t
        elif v != value and start is not None:
            out.append((start, t)); start = None
    if start is not None:
        out.append((start, end))
    return out


def source_at(s: Session, t):
    """Ce que l'appli veut montrer : la règle qui a la main, sinon le jouet de base."""
    src = value_at(s.matrix_source, t, None)
    if src and not src.startswith("base:"):
        return src
    return "base:" + (value_at(s.base, t, None) or (src[5:] if src else "?"))


def show_of(rule_key, rules):
    for r in rules or []:
        if "simple_" + r["id"] == rule_key:
            return r["show"]
    return None


def frame_at(s: Session, light, t):
    vals = None
    for ts, v in s.frames.get(light, []):
        if ts > t:
            break
        vals = v
    return vals


def anomalies(s: Session, initial_rules):
    found = []
    phys = physical_face(s)
    # 1. L'appli et l'accéléromètre ne sont pas d'accord — seulement quand une règle a besoin
    #    de l'orientation (sinon l'appli n'écoute pas le capteur, c'est voulu).
    def needs_orientation(t):
        rules = value_at(s.rule_lists, t, initial_rules) or []
        return any(r["on"] and (r["trigger"] == "FACE_DOWN" or "faceDownOnly" in r["extra"] or r["trigger"] == "DOUBLE_TAP") for r in rules)
    for a, b in intervals(phys, True, s.end):
        if not needs_orientation(a + 1.5):
            continue
        app = value_at(s.app_face, a + 1.5)
        if b - a > 2 and app is not True:
            found.append((a, f"Téléphone retourné ({b - a:.1f} s) mais l'appli ne le voit pas retourné 1,5 s après (valeur : {app})."))
    for a, b in intervals(s.app_face, True, s.end):
        if not needs_orientation(a):
            continue
        if b - a > 2 and value_at(phys, a + 1.0) is not True and s.accel:
            found.append((a, f"L'appli croit le téléphone retourné ({b - a:.1f} s) alors que l'accéléromètre dit le contraire."))
    # 2. Une règle « Retourné » active aurait dû prendre la matrice.
    for a, b in intervals(phys, True, s.end):
        rules = value_at(s.rule_lists, a, initial_rules) or []
        face_rules = [r for r in rules if r["on"] and r["trigger"] == "FACE_DOWN"]
        if not face_rules or b - a < SETTLE_S + 1.5:
            continue
        expected = {"simple_" + r["id"] for r in face_rules}
        shown = [(t, n) for t, n in s.matrix_source if a <= t <= b and n in expected]
        rule_txt = ", ".join(f"{r['pos']}. →{r['show']}" for r in face_rules)
        if not shown:
            found.append((a, f"Retourné {b - a:.1f} s avec la règle {rule_txt} active, mais elle n'a jamais pris la matrice."))
        else:
            delay = shown[0][0] - a
            if delay > SETTLE_S + 2:
                found.append((a, f"La règle « Retourné » a mis {delay:.1f} s à prendre la matrice (attendu ≈ {SETTLE_S:.0f} s)."))
    # 3. Nothing garde la matrice pour lui.
    for i, (t, light) in enumerate(s.selected):
        if light == OUR_LIGHT:
            continue
        nxt = s.selected[i + 1][0] if i + 1 < len(s.selected) else s.end
        if nxt - t > 1:
            found.append((t, f"Nothing affiche « {LIGHT_NAMES.get(light, light)} » à la place de notre jouet pendant {nxt - t:.1f} s."))
    # 4. Notre lumière est visible mais vide alors qu'un jouet devrait s'afficher.
    blanks = []
    for t, vals in s.frames.get(OUR_LIGHT, []):
        blanks.append((t, all(v == 0 for v in vals)))
    for a, b in intervals(blanks, True, s.end):
        src = source_at(s, a + 0.2)
        rules = value_at(s.rule_lists, a, initial_rules)
        shows = src[5:] if src.startswith("base:") else show_of(src, rules)
        visible = value_at(s.selected, a + 0.1, OUR_LIGHT)
        # Noir attendu : rien choisi, visualiseur sans musique, ou règle inconnue (pas de liste).
        if b - a > 4 and visible == OUR_LIGHT and shows not in ("blank", "none", "visualizer", "?", None):
            found.append((a, f"Matrice vide pendant {b - a:.1f} s alors que la source était « {src} »."))
    # 5. Rafales de rechargements.
    rev = sorted(s.revisions); i = 0
    for j in range(len(rev)):
        while rev[j] - rev[i] > 2:
            i += 1
        if j - i + 1 == 8:
            found.append((rev[i], "Rafale de rechargements des règles (8 en moins de 2 s)."))
    return sorted(found)


def svg(vals, size=4):
    if not vals:
        return ""
    cells = []; i = 0
    for r, n in enumerate(ROWS):
        x0 = (13 - n) // 2
        for c in range(n):
            v = vals[i] if i < len(vals) else 0; i += 1
            if v > 0:
                a = 0.25 + 0.75 * min(v, 4095) / 4095
                cells.append(f'<rect x="{(x0 + c) * size}" y="{r * size}" width="{size - 0.6}" height="{size - 0.6}" fill="currentColor" opacity="{a:.2f}"/>')
    return f'<svg class="m" width="{13 * size}" height="{13 * size}" viewBox="0 0 {13 * size} {13 * size}"><circle cx="{6.5 * size}" cy="{6.5 * size}" r="{6.6 * size}" class="disc"/>{"".join(cells)}</svg>'


def report(folder: Path, out: Path):
    s = parse(folder)
    initial_rules = rules_from_prefs(folder / "prefs-debut.xml")
    initial_toys = toys_from_prefs(folder / "prefs-debut.xml")
    found = anomalies(s, initial_rules)
    phys = physical_face(s)
    # Images : une ligne par changement réel de ce qui est visible, au plus une toutes les 0,4 s par lumière.
    shown = []
    last_t = {}; last_v = {}
    for light, frames in s.frames.items():
        for t, vals in frames:
            if last_v.get(light) == vals or t - last_t.get(light, -9) < 0.4:
                continue
            last_t[light] = t; last_v[light] = vals
            shown.append(Event(t, "frame", LIGHT_NAMES.get(light, f"lumière {light}"), frame=vals, light=light))
    for t, light in phys:
        s.events.append(Event(t, "phys", {True: "physiquement : retourné (écran vers le bas)", False: "physiquement : pas retourné", None: "physiquement : ?"}[light]))
    events = sorted(s.events + shown, key=lambda e: e.t)
    labels = {"phys": "Capteur", "app": "Appli croit", "rule": "Règle", "rules": "Règles", "toy": "Jouets",
              "nothing": "Nothing", "matrix": "Matrice", "screen": "Écran", "frame": "Image"}
    rows = []
    for e in events:
        face = value_at(phys, e.t)
        app = value_at(s.app_face, e.t)
        src = source_at(s, e.t)
        vis = value_at(s.selected, e.t, None)
        flag = " flag" if any(abs(t - e.t) < 0.05 for t, _ in found) else ""
        rows.append(
            f'<tr class="{e.kind}{flag}"><td class="t">{clock(e.t)}</td><td><span class="k">{labels[e.kind]}</span></td>'
            f'<td>{svg(e.frame) if e.frame else ""} {html.escape(e.text)}</td>'
            f'<td class="s">{"⬇" if face else "⬆" if face is False else "·"} / {"⬇" if app else "⬆" if app is False else "·"}</td>'
            f'<td class="s">{html.escape(str(src))}</td><td class="s">{html.escape(LIGHT_NAMES.get(vis, str(vis)) if vis else "")}</td></tr>')
    issues = "".join(f'<li><span class="t">{clock(t)}</span> {html.escape(msg)}</li>' for t, msg in found) or "<li>Aucune incohérence détectée.</li>"
    page = f"""<!doctype html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Diagnostic matrice</title><style>
:root{{--bg:#f4f4f1;--ink:#151515;--muted:#6b6b66;--line:#ddd;--card:#fff;--flag:#fde3e3;--accent:#d71921}}
@media (prefers-color-scheme:dark){{:root{{--bg:#0e0e0d;--ink:#eee;--muted:#999;--line:#2a2a28;--card:#171716;--flag:#3a1a1a;--accent:#ec3038}}}}
body{{margin:0;padding:20px 16px;background:var(--bg);color:var(--ink);font:14px/1.4 system-ui,sans-serif}}
h1{{font-size:22px;margin:0 0 4px}} .muted{{color:var(--muted)}}
.card{{background:var(--card);border:1px solid var(--line);border-radius:12px;padding:12px 16px;margin:14px 0}}
ul{{margin:6px 0;padding-left:18px}} li{{margin:4px 0}}
table{{border-collapse:collapse;width:100%;background:var(--card)}} td{{border-top:1px solid var(--line);padding:4px 8px;vertical-align:middle}}
.t{{font-family:ui-monospace,monospace;white-space:nowrap;color:var(--muted)}} .s{{font-size:12px;color:var(--muted);white-space:nowrap}}
.k{{font-size:11px;text-transform:uppercase;letter-spacing:.05em;color:var(--muted)}}
tr.flag{{background:var(--flag)}} tr.rule td,tr.rules td{{font-weight:600}} tr.nothing td:nth-child(3){{color:var(--accent)}}
svg.m{{vertical-align:middle;margin-right:6px}} .disc{{fill:#000;opacity:.85}} svg.m rect{{color:#fff}}
.wrap{{overflow-x:auto}}
</style></head><body>
<h1>Diagnostic matrice</h1>
<div class="muted">Session du {clock(s.start)} au {clock(s.end)} ({(s.end - s.start) / 60:.1f} min) · {len(s.accel)} mesures de l'accéléromètre · {sum(len(v) for v in s.frames.values())} images envoyées à la matrice</div>
<div class="card"><b>Incohérences détectées</b><ul>{issues}</ul></div>
<div class="card"><b>Au début</b> — jouets actifs : {html.escape(", ".join(initial_toys) or "aucun")} · règles actives : {html.escape(describe_rules(initial_rules))}</div>
<div class="muted">Colonnes d'état : capteur / appli (⬇ retourné, ⬆ pas retourné) · source choisie par l'appli · lumière que Nothing laisse visible.</div>
<div class="wrap"><table>{"".join(rows)}</table></div></body></html>"""
    out.write_text(page)
    print(f"{len(found)} incohérence(s) — rapport : {out}")
    for t, msg in found:
        print(f"  {clock(t)}  {msg}")


if __name__ == "__main__":
    folder = Path(sys.argv[1])
    report(folder, Path(sys.argv[2]) if len(sys.argv) > 2 else folder / "rapport.html")
