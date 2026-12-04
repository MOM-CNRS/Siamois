#!/usr/bin/env python3
"""
Génère src/main/resources/collection-project/definition.json : le gabarit « Musée et collection », qui étend le gabarit par défaut
avec les champs du thésaurus complémentaire (th349) sous forme de champs additionnels (aucune colonne en base). Les champs « lien »
deviennent des relations simples ; les autres des champs additionnels.

    python3 -I generate_gabarit_collection.py --rdf "Siamois - Compléments Musée national de Préhistoire_th349.rdf" \\
        --exclude mn0290,mn0365,mn0366,mn0070

Les identifiants de concept sont lus dans l'export OpenTheso du thésaurus importé (retrouvés par l'identifiant du cahier).
--exclude : champs déjà portés par le gabarit par défaut (thésaurus th338).
"""
import argparse, json, os, re
import xml.etree.ElementTree as ET

here = os.path.dirname(os.path.abspath(__file__))
ap = argparse.ArgumentParser()
ap.add_argument("--rdf", required=True)
ap.add_argument("--in", dest="inp", default=os.path.join(here, "champs-musee.json"))
ap.add_argument("--out", default=os.path.join(here, "..", "..", "src", "main", "resources", "collection-project", "definition.json"))
ap.add_argument("--exclude", default="")
a = ap.parse_args()
EXCLUDED = {x.strip() for x in a.exclude.split(",") if x.strip()}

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
# cible des champs lien : d'après le cahier (lieu de conservation, contenant, document, autre fiche)
TARGET = {"mn0077": "SPATIAL_UNIT", "mn0325": "SPATIAL_UNIT", "mn0416": "SPATIAL_UNIT", "mn0228": "SPATIAL_UNIT", "mn0398": "SPATIAL_UNIT",
          "mn0433": "SPATIAL_UNIT", "mn0440": "SPATIAL_UNIT", "mn0450": "SPATIAL_UNIT", "mn0451": "CONTAINER", "mn0070": "CONTAINER",
          "mn0394": "DOCUMENT", "mn0446": "DOCUMENT", "mn0447": "DOCUMENT", "mn0369": "DOCUMENT",
          "mn0395": "STUDY", "mn0299": "STUDY", "mn0298": "STUDY"}
extra, relations, skipped = [], [], []
for f in json.load(open(a.inp, encoding="utf-8")):
    if f["id"] in EXCLUDED:
        continue
    if f["table"] not in TABLE:
        skipped.append((f["id"], f["fr"], "table non configurable par projet"))
        continue
    types = [] if f["types"] in ("", "Tous les types") else [f["types"]]
    page = (", p. %s" % f["page"]) if f["page"] else ""
    desc = (f["defn"].rstrip(".") + ". " if f["defn"] else "") + "Source : SIAMOIS 2026 ; Musée national de Préhistoire (cahier des charges%s)." % page
    common = {"table": TABLE[f["table"]], "types": types, "name": f["fr"], "description": desc, "concept": ids[f["id"]], "reference": f["id"]}
    if f["kind"] == "LINK":
        if f["id"] not in TARGET:
            skipped.append((f["id"], f["fr"], "cible du lien inconnue"))
            continue
        relations.append(dict(common, targets=[TARGET[f["id"]]], mirror="%s (inverse)" % f["fr"]))
    elif f["kind"] in TYPE:
        extra.append(dict(common, fieldType=TYPE[f["kind"]]))
    else:
        skipped.append((f["id"], f["fr"], "type de champ non créable (%s)" % f["kind"]))
out = {"thesaurus": "https://thesaurus.mom.fr/?idt=th349", "extraFields": extra, "relationFields": relations}
os.makedirs(os.path.dirname(a.out), exist_ok=True)
with open(a.out, "w", encoding="utf-8") as fh:
    json.dump(out, fh, ensure_ascii=False, indent=2)
    fh.write("\n")
print("champs additionnels : %d, relations : %d, écartés : %d" % (len(extra), len(relations), len(skipped)))
for s in skipped:
    print("  écarté", *s)
