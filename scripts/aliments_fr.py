#!/usr/bin/env python3
"""
Noms français des aliments USDA, à partir d'un glossaire relu (scripts/aliments_fr/) : traduction WorldGreen, non officielle.

- aliments.txt : début du libellé anglais (l'aliment) -> nom français, genre et nombre ;
- termes.txt   : état, préparation, conditionnement -> terme français, accordé avec l'aliment.

Le libellé d'origine n'est jamais modifié : il reste dans name_en et sur la fiche. Un segment inconnu du glossaire fait
échouer la traduction de ce nom (None) : on ne publie jamais un mélange de français et d'anglais.
"""
from __future__ import annotations

import os
import re

DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "aliments_fr")
FDP = re.compile(r"\s*\(Includes foods for USDA's Food Distribution Program\)", re.I)
# Coquilles et variantes de ponctuation des libellés USDA.
FIXES = [("boiled. drained", "boiled, drained"), ("drained without salt", "drained, without salt"),
         ("cooked without salt", "cooked, without salt"), ("boiled with salt", "boiled, with salt"),
         ("mature cooked", "mature seeds, cooked"), ("skin with salt", "skin, with salt"), ("convolvulus,raw", "convolvulus, raw"),
         (" (0% moisture)", ", (0% moisture)")]


def _load(name: str) -> list[tuple[str, str]]:
    out = []
    with open(os.path.join(DIR, name), encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line and not line.startswith("#"):
                en, fr = line.split(" = ", 1)
                out.append((en.strip(), fr.strip()))
    dup = {k for k, _ in out if sum(1 for x, _ in out if x == k) > 1} if len({k for k, _ in out}) != len(out) else set()
    if dup:
        raise SystemExit(f"{name} : entrées en double {sorted(dup)}")
    return out


def segments(name: str) -> tuple[str, ...]:
    """Libellé -> segments en minuscules, coupés aux virgules hors parenthèses."""
    n = " ".join(FDP.sub("", name).lower().split())
    for a, b in FIXES:
        n = n.replace(a, b)
    out, cur, depth = [], "", 0
    for c in n:
        depth += (c == "(") - (c == ")")
        if c == "," and depth <= 0:
            out.append(cur.strip())
            cur = ""
        else:
            cur += c
    out.append(cur.strip())
    return tuple(s for s in out if s)


def agree(term: str, g: str) -> str:
    """« cru{e}{s} » ou « sec|sèche|secs|sèches » accordé (g : m, f, mp, fp)."""
    if "|" in term:
        term = term.split("|")[("f" in g) + 2 * ("p" in g)]
    term = term.replace("{l}", "l" if "f" in g else "")
    return term.replace("{e}", "e" if "f" in g else "").replace("{s}", "s" if "p" in g else "")


class Translator:
    def __init__(self):
        self.heads = {}
        for en, fr in _load("aliments.txt"):
            name, g = fr.rsplit(" ; ", 1)
            assert g in ("m", "f", "mp", "fp"), en
            self.heads[segments(en)] = (name, g)
        self.terms = {segments(en): fr for en, fr in _load("termes.txt")}
        self.used: set = set()

    def parse(self, name_en: str):
        """-> (aliment, genre, [termes accordés], [segments inconnus]) ou None si l'aliment est inconnu."""
        seg = segments(name_en)
        for n in range(len(seg), 0, -1):
            if seg[:n] in self.heads:
                break
        else:
            return None
        base, g = self.heads[seg[:n]]
        self.used.add(seg[:n])
        terms, last, unknown, i = [], [], [], n
        while i < len(seg):
            for k in range(min(6, len(seg) - i), 0, -1):
                t = self.terms.get(seg[i:i + k])
                if t is not None:
                    self.used.add(seg[i:i + k])
                    if t.startswith("+"):
                        base += " " + agree(t[1:].strip(), g)      # variété, région
                    elif t != "-":
                        # « cru » et le sel se placent à la fin, comme dans la table Ciqual.
                        (last if t.startswith(">") else terms).append(agree(t.lstrip("> "), g))
                    i += k
                    break
            else:
                unknown.append(seg[i])
                i += 1
        # « raw, without skin, cooked » : pesé cru puis cuit ; l'aliment décrit est cuit.
        if any(x.startswith(("cooked", "boiled")) for x in seg):
            last = [t for t in last if not t.startswith("cru")]
        return base, g, terms + last, unknown

    def translate(self, name_en: str) -> str | None:
        p = self.parse(name_en)
        if p is None or p[3]:
            return None
        return ", ".join([p[0]] + p[2])
