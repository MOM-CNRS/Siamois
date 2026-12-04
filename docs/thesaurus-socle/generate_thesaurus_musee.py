#!/usr/bin/env python3
"""
Génère le thésaurus complémentaire « Musée national de Préhistoire » (SKOS / RDF-XML, format d'export OpenTheso).

Il complète th338 sans en reprendre les concepts : seuls les NOUVEAUX champs issus de la proposition du Musée national de
Préhistoire y figurent, rangés sous le concept de leur table. Aucune valeur de liste n'est générée : les champs à liste
portent leur code de champ (SIAMOIS#<code>) mais restent vides ; leurs valeurs seront ajoutées plus tard.

    python3 -I generate_thesaurus_musee.py [--in champs-musee.json] [--out siamois-complement-musee.rdf] [--th th999] [--first-id 2000]

Entrée : champs-musee.json (identifiant du cahier, libellé, table, type de champ, code, définition, page, texte du cahier),
tiré de l'onglet « Champs nouveaux » du classeur d'analyse du cahier des charges et de docs/bilan-champs-musee.csv.
"""
import argparse
import json
import os
import sys
from xml.sax.saxutils import escape

here = os.path.dirname(os.path.abspath(__file__))
ap = argparse.ArgumentParser()
ap.add_argument("--in", dest="inp", default=os.path.join(here, "champs-musee.json"))
ap.add_argument("--out", default=os.path.join(here, "siamois-complement-musee.rdf"))
ap.add_argument("--base", default="https://thesaurus.mom.fr")
ap.add_argument("--th", default="th999", help="identifiant du thésaurus dans les URI (remplacé à l'import)")
ap.add_argument("--first-id", type=int, default=2000)
ap.add_argument("--keep-ids", help="export RDF d'OpenTheso du thésaurus déjà importé : chaque champ y garde son identifiant (retrouvé par "
                                   "l'identifiant du cahier), les nouveaux reçoivent les suivants")
ap.add_argument("--exclude", default="", help="identifiants du cahier à ne pas générer (champs ajoutés ailleurs, par exemple à th338)")
args = ap.parse_args()

BASE, TH, TODAY, CREATOR = args.base, args.th, "2026-12-04", "gregory.bliault"
SOURCE = ("Source : SIAMOIS 2026 ; Musée national de Préhistoire (cahier des charges, version définitive du 31 octobre 2024%s).")

KIND = {
    "TEXT": "Texte court", "TEXTAREA": "Texte long", "INT": "Nombre entier", "DECIMAL": "Nombre décimal", "DATE": "Date",
    "BOOL": "Case à cocher (oui / non)", "ONE": "Liste de vocabulaire, choix unique", "MANY": "Liste de vocabulaire, choix multiple",
    "LINK": "Lien vers une ou plusieurs fiches", "FILE": "Fichier",
}

# table : (notation, libellé fr, libellé en, concept de la table dans th338, définition)
TABLES = {
    "SIAAU": ("TBL_projet", "TBL_project", 1001, "Projet (unité d'action) : l'opération ou l'étude qui regroupe les fiches."),
    "SIASU": ("TBL_lieu", "TBL_place", 1153, "Lieu (unité spatiale) : commune, parcelle, lieu-dit, site…"),
    "SIAS": ("TBL_mobilier", "TBL_finds", 1386, "Mobilier : objet, lot, individu (VAB), prélèvement."),
    "SIAST": ("TBL_etude", "TBL_study", 1640, "Autre (traitement, mouvement, étude) : travail réalisé sur des vestiges ou des prélèvements."),
    "SIAD": ("TBL_document", "TBL_document", 1677, "Document : pièce de la documentation archéologique."),
}

EXCLUDED = {x.strip() for x in args.exclude.split(",") if x.strip()}
fields = [f for f in json.load(open(args.inp, encoding="utf-8")) if f["id"] not in EXCLUDED]
used = [t for t in TABLES if any(f["table"] == t for f in fields)]

# ------------------------------------------------------------------------------------------ concepts
nodes = []  # dicts, dans l'ordre d'écriture
root = dict(key="root", fr="Siamois - Compléments Musée national de Préhistoire", en="Siamois - Musée national de Préhistoire extension",
            notation="SIAMOIS#SIAAUTO", parent=None, children=[], matches=[],
            defn=("Champs complémentaires à th338 issus de la proposition du Musée national de Préhistoire : un concept par champ, rangé sous la "
                  "table qui le porte. Les champs à liste portent leur code mais sans valeurs, à ajouter plus tard. " + SOURCE % ""))
nodes.append(root)
tnode = {}
for t in used:
    fr, en, th338_id, d = TABLES[t]
    n = dict(key=t, fr=fr, en=en, notation="SIAMOIS#" + t, parent=root, children=[],
             matches=["%s/?idc=%d&idt=th338" % (BASE, th338_id)], defn=d + " Concept repris de th338 pour ranger les champs complémentaires.")
    root["children"].append(n)
    tnode[t] = n
    nodes.append(n)

for f in fields:
    t = f["table"]
    notation = ("SIAMOIS#" + f["code"]) if f["code"] else "SIAMOISFIELD#%s.%s" % (t, f["prop"])
    parts = []
    if f["defn"]:
        parts.append(f["defn"].rstrip(".") + ".")
    parts.append(KIND[f["kind"]] + ".")
    if f["code"]:
        parts.append("Code de champ : %s. Valeurs de la liste à ajouter ultérieurement." % f["code"])
    if f["types"]:
        parts.append("Fiches concernées : %s." % f["types"])
    page = (", p. " + f["page"]) if f["page"] else ""
    parts.append(SOURCE % page)
    n = dict(key=f["id"], fr=f["fr"], en=None, notation=notation, parent=tnode[t], children=[], matches=[],
             defn=" ".join(parts),
             note="Identifiant du cahier : %s.%s" % (f["id"], (" Texte du cahier : " + f["cahier"] + ".") if f["cahier"] else ""))
    tnode[t]["children"].append(n)
    nodes.append(n)

keys = [n["key"] for n in nodes]
assert len(set(keys)) == len(keys), "clé en double"
notations = [n["notation"] for n in nodes if n["parent"] is not None and n["parent"] is not root]
assert len(set(notations)) == len(notations), "notation en double : " + str([x for x in notations if notations.count(x) > 1])
ids = {n["key"]: args.first_id + i for i, n in enumerate(nodes)}
if args.keep_ids:
    import re
    import xml.etree.ElementTree as ET
    ns = {"rdf": "http://www.w3.org/1999/02/22-rdf-syntax-ns#", "skos": "http://www.w3.org/2004/02/skos/core#"}
    old = {}
    for d in ET.parse(args.keep_ids).getroot().findall("rdf:Description", ns):
        m = re.search(r"idc=(\d+)", d.get("{%s}about" % ns["rdf"]) or "")
        for n in d.findall("skos:editorialNote", ns):
            k = re.match(r"Identifiant du cahier : (mn\d+)", n.text or "")
            if m and k:
                old[k.group(1)] = int(m.group(1))
    following = max(max(old.values(), default=0), max(ids.values()) if False else 0) + 1
    for n in nodes:  # racine et tables gardent leur place ; les champs retrouvent leur identifiant
        if n["key"] in old:
            ids[n["key"]] = old[n["key"]]
    taken = set(old.values()) | set(range(args.first_id, args.first_id + 1 + len(used)))
    following = max(taken) + 1
    for n in nodes:
        if n["parent"] is not None and n["parent"] is not root and n["key"] not in old:
            ids[n["key"]] = following
            following += 1
URI = {k: "%s/?idc=%d&idt=%s" % (BASE, v, TH) for k, v in ids.items()}
SCHEME = "%s/api/ark:/66666/%s" % (BASE, TH)


def x(s):
    return escape(s, {'"': "&quot;"})


out = []
w = out.append
w('<?xml version="1.0" encoding="UTF-8"?>')
w('<rdf:RDF\n\txmlns:skos="http://www.w3.org/2004/02/skos/core#"\n\txmlns:dc="http://purl.org/dc/elements/1.1/"\n'
  '\txmlns:dcterms="http://purl.org/dc/terms/"\n\txmlns:geo="http://www.w3.org/2003/01/geo/wgs84_pos#"\n'
  '\txmlns:iso-thes="http://purl.org/iso25964/skos-thes#"\n\txmlns:opentheso="http://purl.org/umu/uneskos#"\n'
  '\txmlns:foaf="http://xmlns.com/foaf/0.1/"\n\txmlns:owl="http://www.w3.org/2002/07/owl#"\n'
  '\txmlns:wdt="http://www.opengis.net/ont/geosparql#"\n\txmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">\n')
w('<rdf:Description rdf:about="%s">' % SCHEME)
w('\t<rdf:type rdf:resource="http://www.w3.org/2004/02/skos/core#ConceptScheme"/>')
w('\t<skos:prefLabel xml:lang="fr">Siamois - Compléments Musée national de Préhistoire</skos:prefLabel>')
w('\t<skos:hasTopConcept rdf:resource="%s"/>' % x(URI["root"]))
w('\t<dcterms:creator>%s</dcterms:creator>\n\t<dcterms:contributor>%s</dcterms:contributor>' % (CREATOR, CREATOR))
w('\t<dcterms:title>Siamois - Compléments Musée national de Préhistoire</dcterms:title>')
w('\t<dcterms:description xml:lang="fr">Extension de th338 : champs ajoutés pour le Musée national de Préhistoire. %s</dcterms:description>' % x(SOURCE % ""))
w('\t<dcterms:language>fr</dcterms:language>')
w('\t<dcterms:modified rdf:datatype="http://www.w3.org/2001/XMLSchema#date">%s</dcterms:modified>' % TODAY)
w('</rdf:Description>\n')

for n in nodes:
    w('<rdf:Description rdf:about="%s">' % x(URI[n["key"]]))
    w('\t<rdf:type rdf:resource="http://www.w3.org/2004/02/skos/core#Concept"/>')
    if n["en"]:
        w('\t<skos:prefLabel xml:lang="en">%s</skos:prefLabel>' % x(n["en"]))
    w('\t<skos:prefLabel xml:lang="fr">%s</skos:prefLabel>' % x(n["fr"]))
    for m in n["matches"]:
        w('\t<skos:exactMatch rdf:resource="%s"/>' % x(m))
    if n["parent"] is not None:
        w('\t<skos:broader rdf:resource="%s"/>' % x(URI[n["parent"]["key"]]))
    for c in n["children"]:
        w('\t<skos:narrower rdf:resource="%s"/>' % x(URI[c["key"]]))
    w('\t<skos:inScheme rdf:resource="%s"/>' % SCHEME)
    if n is root:
        w('\t<skos:topConceptOf rdf:resource="%s"/>' % SCHEME)
    w('\t<skos:notation>%s</skos:notation>' % x(n["notation"]))
    w('\t<dcterms:created rdf:datatype="http://www.w3.org/2001/XMLSchema#date">%s</dcterms:created>' % TODAY)
    w('\t<dcterms:modified rdf:datatype="http://www.w3.org/2001/XMLSchema#date">%s</dcterms:modified>' % TODAY)
    w('\t<dcterms:identifier>%d</dcterms:identifier>' % ids[n["key"]])
    w('\t<dcterms:creator>%s</dcterms:creator>' % CREATOR)
    w('\t<skos:definition xml:lang="fr">%s</skos:definition>' % x(n["defn"]))
    if n.get("note"):
        w('\t<skos:editorialNote xml:lang="fr">%s</skos:editorialNote>' % x(n["note"]))
    w('</rdf:Description>\n')
w('</rdf:RDF>')

with open(args.out, "w", encoding="utf-8") as fh:
    fh.write("\n".join(out) + "\n")
print("concepts : %d (1 racine, %d tables, %d champs dont %d à liste sans valeurs)" %
      (len(nodes), len(used), len(fields), sum(1 for f in fields if f["code"])))
print("écrit :", args.out)
