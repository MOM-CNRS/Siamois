#!/usr/bin/env python3
"""
Génère src/main/resources/musee-project/definition.json : le gabarit « Musée national de Préhistoire », qui étend le gabarit par
défaut avec les champs du thésaurus complémentaire (th348) sous forme de champs additionnels (aucune colonne en base).

    python3 -I generate_gabarit_musee.py --rdf "Siamois - Compléments Musée national de Préhistoire_th348.rdf"

Les identifiants de concept sont lus dans l'export OpenTheso du thésaurus importé (retrouvés par l'identifiant du cahier).
"""
import argparse, json, os, re
import xml.etree.ElementTree as ET

here = os.path.dirname(os.path.abspath(__file__))
ap = argparse.ArgumentParser()
ap.add_argument("--rdf", required=True)
ap.add_argument("--in", dest="inp", default=os.path.join(here, "champs-musee.json"))
ap.add_argument("--out", default=os.path.join(here, "..", "..", "src", "main", "resources", "musee-project", "definition.json"))
a = ap.parse_args()

NS = {"rdf": "http://www.w3.org/1999/02/22-rdf-syntax-ns#", "skos": "http://www.w3.org/2004/02/skos/core#"}
ids = {}
for d in ET.parse(a.rdf).getroot().findall("rdf:Description", NS):
    m = re.search(r"idc=(\d+)", d.get("{%s}about" % NS["rdf"]) or "")
    for n in d.findall("skos:editorialNote", NS):
        k = re.match(r"Identifiant du cahier : (mn\d+)", n.text or "")
        if m and k:
            ids[k.group(1)] = m.group(1)

TABLE = {"SIAS": "MOBILIER", "SIAST": "STUDY", "SIAD": "DOCUMENT"}
TYPE = {"TEXT": "TEXT", "TEXTAREA": "TEXT", "INT": "INTEGER", "DECIMAL": "DECIMAL", "DATE": "DATETIME", "BOOL": "BOOLEAN",
        "ONE": "SELECT_ONE", "MANY": "SELECT_MULTIPLE"}
fields, skipped = [], []
for f in json.load(open(a.inp, encoding="utf-8")):
    if f["table"] not in TABLE or f["kind"] not in TYPE:
        skipped.append((f["id"], f["fr"], "table non configurable par projet" if f["table"] not in TABLE else "type de champ non créable (%s)" % f["kind"]))
        continue
    types = [] if f["types"] in ("", "Tous les types") else [f["types"]]
    page = (", p. %s" % f["page"]) if f["page"] else ""
    desc = (f["defn"].rstrip(".") + ". " if f["defn"] else "") + "Source : SIAMOIS 2026 ; Musée national de Préhistoire (cahier des charges%s)." % page
    fields.append({"table": TABLE[f["table"]], "types": types, "name": f["fr"], "description": desc,
                   "fieldType": TYPE[f["kind"]], "concept": ids[f["id"]], "reference": f["id"]})
out = {"thesaurus": "https://thesaurus.mom.fr/?idt=th348", "extraFields": fields}
os.makedirs(os.path.dirname(a.out), exist_ok=True)
json.dump(out, open(a.out, "w", encoding="utf-8"), ensure_ascii=False, indent=2)
open(a.out, "a").write("\n")
print("champs additionnels : %d ; écartés : %d" % (len(fields), len(skipped)))
for s in skipped:
    print("  écarté", *s)
