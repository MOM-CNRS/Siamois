#!/usr/bin/env bash
# Exporte les fiches (nœuds) et les liens de relation_link (arêtes) de la base SIAMOIS locale
# au format CSV de `neo4j-admin database import` (en-têtes :ID / :START_ID / :END_ID / :TYPE / :LABEL),
# plus un script Cypher (LOAD CSV) pour un import dans une base déjà en route.
#
# Usage : scripts/export-neo4j.sh [dossier-de-sortie] [--project <id>]
#   --project : n'exporte que les fiches de ce projet (UE, mobilier, phases, contenants, documents, études), le projet
#   lui-même, les fiches qu'un lien du projet atteint (lieux…), et les liens entre ces nœuds.
# Connexion : variables PG* habituelles (défaut : localhost, siamois/siamois, base siamois).
set -euo pipefail

OUT="target/neo4j-export"; PROJECT=""
while [ $# -gt 0 ]; do
  case "$1" in
    --project) PROJECT="$2"; shift 2 ;;
    *) OUT="$1"; shift ;;
  esac
done
[[ -z "$PROJECT" || "$PROJECT" =~ ^[0-9]+$ ]] || { echo "--project attend un identifiant numérique" >&2; exit 1; }
export PGHOST="${PGHOST:-localhost}" PGPORT="${PGPORT:-5432}" PGUSER="${PGUSER:-siamois}"
export PGPASSWORD="${PGPASSWORD:-siamois}" PGDATABASE="${PGDATABASE:-siamois}"
mkdir -p "$OUT"
OUT="$(cd "$OUT" && pwd)"

# Les nœuds du projet : ses fiches, lui-même, et les extrémités de ses liens. Sans --project, tout.
SCOPE="SELECT 'RECORDING_UNIT:' || recording_unit_id FROM recording_unit WHERE fk_action_unit_id = ${PROJECT:-0}
  UNION SELECT 'SPECIMEN:' || specimen_id FROM specimen WHERE fk_action_unit_id = ${PROJECT:-0}
  UNION SELECT 'PHASE:' || phase_id FROM phase WHERE fk_action_unit_id = ${PROJECT:-0}
  UNION SELECT 'CONTAINER:' || container_id FROM container WHERE fk_action_unit_id = ${PROJECT:-0}
  UNION SELECT 'DOCUMENT:' || document_id FROM siamois_document WHERE fk_action_unit_id = ${PROJECT:-0}
  UNION SELECT 'STUDY:' || study_id FROM study WHERE fk_action_unit_id = ${PROJECT:-0}
  UNION SELECT 'ACTION_UNIT:' || action_unit_id FROM action_unit WHERE action_unit_id = ${PROJECT:-0}
  UNION SELECT source_kind || ':' || source_id FROM relation_link WHERE fk_action_unit_id = ${PROJECT:-0}
  UNION SELECT target_kind || ':' || target_id FROM relation_link WHERE fk_action_unit_id = ${PROJECT:-0}"
if [ -n "$PROJECT" ]; then
  NODE_FILTER="WHERE \"nodeId:ID\" IN ($SCOPE)"
  EDGE_FILTER="WHERE l.source_kind || ':' || l.source_id IN ($SCOPE) AND l.target_kind || ':' || l.target_id IN ($SCOPE)"
else
  NODE_FILTER=""; EDGE_FILTER=""
fi

# Nœuds : une ligne par fiche, identifiée par KIND:id (les ids se recoupent entre tables).
psql -v ON_ERROR_STOP=1 > "$OUT/nodes.csv" <<SQL
COPY (SELECT * FROM (
  SELECT 'RECORDING_UNIT:' || recording_unit_id AS "nodeId:ID", full_identifier AS name, recording_unit_id AS "sourceId:long",
         fk_institution_id AS "institutionId:long", 'RecordingUnit' AS ":LABEL" FROM recording_unit
  UNION ALL SELECT 'SPECIMEN:' || specimen_id, full_identifier, specimen_id, fk_institution_id, 'Specimen' FROM specimen
  UNION ALL SELECT 'PHASE:' || phase_id, identifier, phase_id, fk_institution_id, 'Phase' FROM phase
  UNION ALL SELECT 'CONTAINER:' || container_id, identifier, container_id, fk_institution_id, 'Container' FROM container
  UNION ALL SELECT 'DOCUMENT:' || document_id, identifier, document_id, fk_institution_id, 'Document' FROM siamois_document
  UNION ALL SELECT 'STUDY:' || study_id, identifier, study_id, fk_institution_id, 'Study' FROM study
  UNION ALL SELECT 'ACTION_UNIT:' || action_unit_id, full_identifier, action_unit_id, fk_institution_id, 'Project' FROM action_unit
  UNION ALL SELECT 'SPATIAL_UNIT:' || spatial_unit_id, name, spatial_unit_id, fk_institution_id, 'Place' FROM spatial_unit
) n $NODE_FILTER) TO STDOUT WITH (FORMAT csv, HEADER true)
SQL

# Arêtes : un lien = une arête, du côté source vers le côté cible. Le type de l'arête est le libellé du champ du côté
# source (« Contient », « Antérieur »…), traduit par scripts/neo4j_translate.py ; `inverse` est le libellé du champ de
# l'autre côté (« Fait partie de ») et `hierarchical` dit si la relation est un arbre (la source est alors le parent).
psql -v ON_ERROR_STOP=1 > "$OUT/relationships.csv" <<SQL
COPY (
  SELECT l.source_kind || ':' || l.source_id AS ":START_ID",
         l.target_kind || ':' || l.target_id AS ":END_ID",
         coalesce(sf.label, '') AS ":TYPE",
         l.relation_link_id AS "linkId:long",
         d.relation_definition_id AS "definitionId:long",
         sf.label AS definition,
         coalesce(tf.label, sf.label) AS inverse,
         d.is_hierarchical::text AS "hierarchical:boolean",
         (SELECT cl.label FROM concept_label cl WHERE cl.fk_concept_id = l.fk_qualifier_concept_id
          ORDER BY (cl.lang_code = 'fr') DESC, cl.concept_label_id LIMIT 1) AS qualifier,
         l.uncertain::text AS "uncertain:boolean",
         l.fk_action_unit_id AS "projectId:long",
         l.fk_institution_id AS "institutionId:long"
  FROM relation_link l
  JOIN relation_definition d ON d.relation_definition_id = l.fk_relation_definition_id
  JOIN custom_field sf ON sf.custom_field_id = d.fk_source_field_id
  LEFT JOIN custom_field tf ON tf.custom_field_id = d.fk_target_field_id
  $EDGE_FILTER
  ORDER BY l.relation_link_id
) TO STDOUT WITH (FORMAT csv, HEADER true)
SQL
"$(dirname "$0")/neo4j_translate.py" "$OUT"

# Import dans une base Neo4j en route : copier les deux CSV dans le dossier `import` de Neo4j, puis exécuter ce script.
cat > "$OUT/import.cypher" <<'CYPHER'
CREATE CONSTRAINT node_id IF NOT EXISTS FOR (n:SiamoisNode) REQUIRE n.nodeId IS UNIQUE;

LOAD CSV WITH HEADERS FROM 'file:///nodes.csv' AS row
CALL (row) {
  CREATE (n:SiamoisNode {nodeId: row.`nodeId:ID`, name: row.name,
                         sourceId: toInteger(row.`sourceId:long`), institutionId: toInteger(row.`institutionId:long`)})
  WITH n, row CALL apoc.create.addLabels(n, [row.`:LABEL`]) YIELD node RETURN count(*) AS c
} IN TRANSACTIONS OF 5000 ROWS;

LOAD CSV WITH HEADERS FROM 'file:///relationships.csv' AS row
CALL (row) {
  MATCH (a:SiamoisNode {nodeId: row.`:START_ID`}), (b:SiamoisNode {nodeId: row.`:END_ID`})
  CALL apoc.create.relationship(a, row.`:TYPE`, {linkId: toInteger(row.`linkId:long`),
       definitionId: toInteger(row.`definitionId:long`), definition: row.definition, inverse: row.inverse,
       hierarchical: row.`hierarchical:boolean` = 'true', qualifier: row.qualifier,
       uncertain: row.`uncertain:boolean` = 'true', projectId: toInteger(row.`projectId:long`),
       institutionId: toInteger(row.`institutionId:long`)}, b) YIELD rel RETURN count(*) AS c
} IN TRANSACTIONS OF 5000 ROWS;
CYPHER

echo "Export dans $OUT : $(($(wc -l < "$OUT/nodes.csv") - 1)) nœuds, $(($(wc -l < "$OUT/relationships.csv") - 1)) arêtes"
