#!/usr/bin/env python3
"""Turns Wireshark's `manuf` file (derived from the IEEE registry) into app/src/main/assets/oui.tsv.

Usage: python3 scripts/oui-from-manuf.py <manuf> [out]
Only 24-bit blocks are kept; "AABBCC<TAB>Vendor" per line (the full vendor name, else the short one).
"""
import re, sys, pathlib

src = pathlib.Path(sys.argv[1])
out = pathlib.Path(sys.argv[2] if len(sys.argv) > 2 else "app/src/main/assets/oui.tsv")
rows = {}
for line in src.read_text(encoding="utf-8", errors="replace").splitlines():
    if not line or line.startswith("#"):
        continue
    parts = [p.strip() for p in line.split("\t")]
    if len(parts) < 2 or not re.fullmatch(r"[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){2}", parts[0]):
        continue  # skips /28 and /36 sub-blocks
    name = (parts[2] if len(parts) > 2 and parts[2].strip() else parts[1]).strip()
    if name:
        rows[parts[0].replace(":", "").upper()] = name
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text("".join(f"{k}\t{v}\n" for k, v in sorted(rows.items())), encoding="utf-8")
print(f"{len(rows)} Hersteller -> {out} ({out.stat().st_size // 1024} kB)")
