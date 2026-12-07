#!/usr/bin/env python3
"""Transforme l'export CSV (scripts/export-neo4j.sh) en un script Cypher autonome, sans APOC ni fichier,
à coller dans le Query d'Aura ou à passer à cypher-shell.

Usage : scripts/neo4j_csv_to_cypher.py [dossier-export]   (défaut : target/neo4j-export)
Sortie : <dossier>/aura.cypher
"""
import csv, json, sys
from collections import defaultdict

d = (sys.argv[1] if len(sys.argv) > 1 else "target/neo4j-export").rstrip("/")


def lit(value):  # littéral Cypher : les valeurs sont du JSON, mais les clés de map n'ont pas de guillemets
    if isinstance(value, dict):
        return "{" + ", ".join(f"{k}: {lit(v)}" for k, v in value.items()) + "}"
    if isinstance(value, list):
        return "[" + ", ".join(lit(v) for v in value) + "]"
    return json.dumps(value, ensure_ascii=False)


nodes = defaultdict(list)
for r in csv.DictReader(open(f"{d}/nodes.csv", encoding="utf-8")):
    nodes[r[":LABEL"]].append({"id": r["nodeId:ID"], "name": r["name"], "sourceId": int(r["sourceId:long"]),
                               "institutionId": int(r["institutionId:long"] or 0) or None})
rels = defaultdict(list)
for r in csv.DictReader(open(f"{d}/relationships.csv", encoding="utf-8")):
    rels[r[":TYPE"]].append({"a": r[":START_ID"], "b": r[":END_ID"], "linkId": int(r["linkId:long"]),
                             "definitionId": int(r["definitionId:long"]), "definition": r["definition"], "inverse": r["inverse"],
                             "hierarchical": r["hierarchical:boolean"] == "true",
                             "qualifier": r["qualifier"] or None, "uncertain": r["uncertain:boolean"] == "true",
                             "projectId": int(r["projectId:long"]) if r["projectId:long"] else None,
                             "institutionId": int(r["institutionId:long"]) if r["institutionId:long"] else None})

LABEL_OF = {"RECORDING_UNIT": "RecordingUnit", "SPECIMEN": "Specimen", "PHASE": "Phase", "CONTAINER": "Container",
            "DOCUMENT": "Document", "STUDY": "Study", "ACTION_UNIT": "Project", "SPATIAL_UNIT": "Place"}

# Un seul label par nœud (le type de fiche) : Neo4j colore d'après le premier label, un label commun les uniformiserait.
out = [f"CREATE CONSTRAINT {label.lower()}_node_id IF NOT EXISTS FOR (n:{label}) REQUIRE n.nodeId IS UNIQUE;"
       for label in nodes]
for label, rows in nodes.items():
    out.append(f"UNWIND {lit(rows)} AS row\nMERGE (n:{label} {{nodeId: row.id}})\n"
               "SET n.name = row.name, n.sourceId = row.sourceId, n.institutionId = row.institutionId;")
groups = defaultdict(list)  # (type, label du départ, label de l'arrivée) : les extrémités sont retrouvées par index
for typ, rows in rels.items():
    for row in rows:
        groups[(typ, LABEL_OF[row["a"].split(":")[0]], LABEL_OF[row["b"].split(":")[0]])].append(row)
for (typ, la, lb), rows in groups.items():
    out.append(f"UNWIND {lit(rows)} AS row\nMATCH (a:{la} {{nodeId: row.a}}), (b:{lb} {{nodeId: row.b}})\n"
               f"MERGE (a)-[r:{typ} {{linkId: row.linkId}}]->(b)\n"
               "SET r.definitionId = row.definitionId, r.definition = row.definition, r.inverse = row.inverse, "
               "r.hierarchical = row.hierarchical, r.qualifier = row.qualifier, r.uncertain = row.uncertain, "
               "r.projectId = row.projectId, r.institutionId = row.institutionId;")
open(f"{d}/aura.cypher", "w", encoding="utf-8").write("\n\n".join(out) + "\n")
print(f"{d}/aura.cypher : {sum(map(len, nodes.values()))} nœuds, {sum(map(len, rels.values()))} arêtes, "
      f"{len(out)} instructions")
