#!/usr/bin/env python3
"""Traduit les libellés de champs de relationships.csv (clés i18n comme common.field.children) avec
src/main/resources/language/messages_fr.properties, et dérive :TYPE du libellé du champ source
(« Contient » -> CONTIENT, « Parcelles et adresses de la commune » -> PARCELLES_ET_ADRESSES_DE_LA_COMMUNE).
Un libellé saisi à la main dans l'application reste tel quel. Usage : neo4j_translate.py <dossier-export>"""
import csv, os, re, sys, unicodedata

out = sys.argv[1]
messages = {}
path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src/main/resources/language/messages_fr.properties")
for line in open(path, encoding="utf-8"):
    if "=" in line and not line.lstrip().startswith("#"):
        k, v = line.split("=", 1)
        messages[k.strip()] = v.strip()


def tr(label):
    return messages.get(label, label)


def type_of(label):
    ascii_ = unicodedata.normalize("NFKD", label).encode("ascii", "ignore").decode()
    return re.sub(r"[^A-Za-z0-9]+", "_", ascii_).strip("_").upper() or "RELATION"


f = f"{out}/relationships.csv"
rows = list(csv.DictReader(open(f, encoding="utf-8")))
for r in rows:
    r["definition"], r["inverse"] = tr(r["definition"]), tr(r["inverse"])
    r[":TYPE"] = type_of(r["definition"])
with open(f, "w", encoding="utf-8", newline="") as h:
    w = csv.DictWriter(h, fieldnames=list(rows[0].keys()), lineterminator="\n")
    w.writeheader()
    w.writerows(rows)
