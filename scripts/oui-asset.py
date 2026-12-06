#!/usr/bin/env python3
"""Turns the IEEE MA-L list (oui.csv) into app/src/main/assets/oui.tsv ("AABBCC<TAB>Vendor" per line).

    python3 scripts/oui-asset.py ~/Downloads/oui.csv

Get oui.csv in a browser from https://standards-oui.ieee.org/oui/oui.csv (the server rejects scripted downloads).
"""
import csv, re, sys, pathlib

SUFFIX = re.compile(r"[,.]?\s*(co\.?,?\s*ltd\.?|ltd\.?|inc\.?|corp(oration)?\.?|gmbh|s\.?a\.?|llc|b\.?v\.?|ag|limited)\s*$", re.I)

def short(name: str) -> str:
    name = " ".join(name.split())
    prev = None
    while prev != name:           # strip stacked suffixes like "Co., Ltd."
        prev, name = name, SUFFIX.sub("", name).strip().rstrip(",.")
    return name

def main(src: str) -> None:
    out = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets/oui.tsv"
    out.parent.mkdir(parents=True, exist_ok=True)
    seen, n = set(), 0
    with open(src, newline="", encoding="utf-8", errors="replace") as f, open(out, "w", encoding="utf-8") as o:
        for row in csv.DictReader(f):
            key = (row.get("Assignment") or "").strip().upper()
            org = (row.get("Organization Name") or "").strip()
            if len(key) != 6 or key in seen or not org or org.lower() == "private":
                continue
            seen.add(key); o.write(f"{key}\t{short(org)}\n"); n += 1
    print(f"{n} Hersteller -> {out} ({out.stat().st_size // 1024} KB)")

if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
