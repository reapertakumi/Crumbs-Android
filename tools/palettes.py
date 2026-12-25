#!/usr/bin/env python3
"""Makes Palettes.kt from the Crumbs web app, so the app has exactly the same colors.

    python3 tools/palettes.py ../Crumbs/web
"""
import re, sys, pathlib

web = pathlib.Path(sys.argv[1])
css = (web / "style.css").read_text() + (web / "styles.css").read_text()
names = dict(re.findall(r'<option value="([\w-]+)">([^<]+)</option>', re.search(r'<select id="set-palette".*?</select>', (web / "index.html").read_text(), re.S).group(0)))
styles = re.findall(r"^  (\w+): \{ name: '([^']+)'.*?pal: '([\w-]+)'", (web / "theme.js").read_text(), re.M)

colors = {"mono": [dict(bg="#ffffff", fg="#000000", muted="#6b6b6b", line="#e4e4e4", soft="#f5f5f5", hover="#eeeeee"),
                   dict(bg="#000000", fg="#ffffff", muted="#9a9a9a", line="#2a2a2a", soft="#111111", hover="#1a1a1a")]}
for m in re.finditer(r'^:[^{\n]*\[data-palette="([\w-]+)"\](\[data-dark\])? \{ (--bg:[^}]*)\}', css, re.M):
    dark = "[data-dark]" in m.group(0).split("{")[0]
    v = {k: ("#" + "".join(c * 2 for c in x[1:]) if len(x) == 4 else x) for k, x in re.findall(r"--([\w-]+): (#[0-9a-f]+)", m.group(3))}
    colors.setdefault(m.group(1), [None, None])[dark] = v

def pal(v):
    x = lambda k: "0xFF" + v[k][1:].upper() if k in v else "0"
    return "Pal(" + ", ".join(x(k) for k in ("bg", "soft", "hover", "line", "fg", "muted", "accent", "accent-fg", "side")) + ")"

taken = {p for _, _, p in styles}
rows = [("mono", "Black & white", "COLORS")] + [(k, n, "COLORS") for k, n in names.items() if k != "mono" and k not in taken and k in colors]
rows += [(p, n, "STYLES") for _, n, p in styles]
out = ["package io.github.reapertakumi.crumbs", "",
       "// Made by tools/palettes.py from the Crumbs web app. Don't edit by hand.", "",
       "/** The colors of one theme by day or by night. 0 = the theme leaves it to the app. */",
       "class Pal(val bg: Long, val soft: Long, val hover: Long, val line: Long, val fg: Long, val muted: Long,",
       "    val accent: Long, val accentFg: Long, val side: Long)", "",
       "class Theme(val id: String, val name: String, val day: Pal, val night: Pal)", "",
       "object Palettes {"]
for group, doc in (("COLORS", "Color themes."), ("STYLES", "The colors that belong to the web app's styles.")):
    out += [f"    /** {doc} */", f"    val {group} = listOf("]
    for k, n, g in rows:
        if g == group:
            d, t = colors[k]
            out += [f'        Theme("{k}", "{n}",', f"            {pal(d)},", f"            {pal(t)}),"]
    out += ["    )"]
out += ["    private val all = (COLORS + STYLES).associateBy { it.id }", "    fun of(id: String?): Theme? = all[id]", "}", ""]
p = pathlib.Path(__file__).parent.parent / "app/src/main/java/io/github/reapertakumi/crumbs/Palettes.kt"
p.write_text("\n".join(out))
print(len(rows), "themes:", ", ".join(n for _, n, _ in rows))
