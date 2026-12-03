#!/usr/bin/env python3
"""Lot 2 UE hierarchy bench: before = recording_unit_hierarchy, after = relation_link. Server-side times
(planning + execution of EXPLAIN ANALYZE), median of 5 after 1 warm-up. usage: bench.py DB small|big"""
import subprocess, sys, re, statistics, json, os
DB, SCALE = sys.argv[1], sys.argv[2]
PS = int(sys.argv[3]) if len(sys.argv) > 3 else 20
HERE = os.path.dirname(os.path.abspath(__file__))
def psql(script):
    r = subprocess.run([f"{HERE}/p.sh", DB], input=script, capture_output=True, text=True, env={**os.environ, "LC_ALL": "C"})
    if r.returncode: print(r.stderr[:2000]); 
    return r.stdout
def q(sql): return psql(sql).strip()

if SCALE == "big":
    P, ROOT, MID, LEAF, SUB, PAGE0, OFF = 1, 1, 100, 20000, 2, list(range(1, PS+1)), list(range(15001, 15001+PS))
    SEARCH, RARE = "%RU-1-12%", "%RU-1-29999%"
    NEWPARENT = 29000
else:
    P, ROOT, MID, LEAF, SUB, PAGE0, OFF = 1, 1, 7, 100, 2, list(range(1, PS+1)), list(range(61, 61+PS))
    SEARCH, RARE = "%RU-1-1%", "%RU-1-119%"
    NEWPARENT = 110
DEF = "(SELECT d.relation_definition_id FROM relation_definition d WHERE d.fk_source_field_id = -320)"
RU = "'RECORDING_UNIT'"
NQ = ("CAST(NULL AS text) AS role, CAST(NULL AS bigint) AS concept_id, CAST(NULL AS boolean) AS asynchronous, "
      "CAST(NULL AS boolean) AS concept_direction, CAST(NULL AS boolean) AS uncertain, CAST(NULL AS bigint) AS link_id")
LK = f"h.fk_relation_definition_id = {DEF} AND h.source_kind = {RU} AND h.target_kind = {RU}"
def lst(ids): return ",".join(map(str, ids))

def pairs(v, side):  # side: parents|children
    if v == "old":
        a, b = ("fk_child_id", "fk_parent_id") if side == "parents" else ("fk_parent_id", "fk_child_id")
        return f"SELECT h.{a} AS owner_id, h.{b} AS target_id, {NQ} FROM recording_unit_hierarchy h"
    a, b = ("target_id", "source_id") if side == "parents" else ("source_id", "target_id")
    return f"SELECT h.{a} AS owner_id, h.{b} AS target_id, {NQ} FROM relation_link h WHERE {LK}"
def values(v, side):
    return (f"SELECT p.owner_id, p.target_id, t.full_identifier AS label, p.role, p.concept_id, c.external_id AS concept_external_id, "
            f"p.asynchronous, p.concept_direction, p.uncertain, p.link_id FROM ({pairs(v, side)}) p "
            f"JOIN recording_unit t ON t.recording_unit_id = p.target_id LEFT JOIN concept c ON c.concept_id = p.concept_id")
def previews(v, side, owners, limit=10):
    return ("SELECT owner_id, target_id, label, total FROM (SELECT v.*, row_number() OVER (PARTITION BY v.owner_id ORDER BY lower(v.label) NULLS LAST, v.target_id) AS rn, "
            f"count(*) OVER (PARTITION BY v.owner_id) AS total FROM ({values(v, side)}) v WHERE v.owner_id IN ({lst(owners)})) ranked WHERE rn <= {limit} ORDER BY owner_id, rn")
def across(v, owner):
    return (f"SELECT k.* FROM (SELECT 'parents' AS kind, 0 AS kind_order, v.* FROM ({values(v,'parents')}) v UNION ALL "
            f"SELECT 'children', 1, v.* FROM ({values(v,'children')}) v) k WHERE k.owner_id = {owner} ORDER BY k.kind_order, lower(k.label) NULLS LAST, k.target_id LIMIT {PS}")
def across_count(v, owner):
    return (f"SELECT count(*) FROM (SELECT 'parents' AS kind, 0 AS kind_order, v.* FROM ({values(v,'parents')}) v UNION ALL "
            f"SELECT 'children', 1, v.* FROM ({values(v,'children')}) v) k WHERE k.owner_id = {owner}")
def edges(v, ids, up):  # up: [child, parent]
    if v == "old":
        return (f"SELECT h.fk_child_id, h.fk_parent_id FROM recording_unit_hierarchy h WHERE h.fk_child_id IN ({lst(ids)})" if up
                else f"SELECT h.fk_parent_id, h.fk_child_id FROM recording_unit_hierarchy h WHERE h.fk_parent_id IN ({lst(ids)})")
    return (f"SELECT l.target_id, l.source_id FROM relation_link l WHERE l.fk_relation_definition_id = {DEF} AND l.target_kind = {RU} AND l.source_kind = {RU} AND l.target_id IN ({lst(ids)})" if up
            else f"SELECT l.source_id, l.target_id FROM relation_link l WHERE l.fk_relation_definition_id = {DEF} AND l.source_kind = {RU} AND l.target_kind = {RU} AND l.source_id IN ({lst(ids)})")
def counts(v, ids, up):
    if v == "old":
        c = "fk_child_id" if up else "fk_parent_id"
        return f"SELECT h.{c}, COUNT(*) FROM recording_unit_hierarchy h WHERE h.{c} IN ({lst(ids)}) GROUP BY h.{c}"
    c, o = ("target_id", "source_kind") if up else ("source_id", "target_kind")
    return (f"SELECT l.{c}, COUNT(*) FROM relation_link l WHERE l.fk_relation_definition_id = {DEF} AND l.source_kind = {RU} AND l.target_kind = {RU} AND l.{c} IN ({lst(ids)}) GROUP BY l.{c}")
def closure(v, seeds):
    arr = f"ARRAY[{lst(seeds)}]::bigint[]"
    if v == "old":
        return (f"WITH RECURSIVE ascend(id) AS (SELECT seed FROM unnest(CAST({arr} AS BIGINT[])) AS seed UNION SELECT h.fk_parent_id FROM recording_unit_hierarchy h JOIN ascend a ON h.fk_child_id = a.id) SELECT id FROM ascend")
    return (f"WITH RECURSIVE ascend(id) AS (SELECT seed FROM unnest(CAST({arr} AS BIGINT[])) AS seed UNION SELECT l.source_id FROM ascend a JOIN relation_link l ON l.target_kind = {RU} AND l.target_id = a.id "
            f"WHERE l.fk_relation_definition_id = {DEF} AND l.source_kind = {RU}) SELECT id FROM ascend")
def descendants(v, u):
    if v == "old":
        return (f"WITH RECURSIVE below(id) AS (SELECT h.fk_child_id FROM recording_unit_hierarchy h WHERE h.fk_parent_id = {u} UNION SELECT h.fk_child_id FROM recording_unit_hierarchy h JOIN below b ON h.fk_parent_id = b.id) SELECT COUNT(*) FROM below")
    return (f"WITH RECURSIVE below(id) AS (SELECT l.target_id FROM relation_link l WHERE l.fk_relation_definition_id = {DEF} AND l.source_kind = {RU} AND l.source_id = {u} AND l.target_kind = {RU} "
            f"UNION SELECT l.target_id FROM below b JOIN relation_link l ON l.source_kind = {RU} AND l.source_id = b.id WHERE l.fk_relation_definition_id = {DEF} AND l.target_kind = {RU}) SELECT COUNT(*) FROM below")
SCOPE = f"ru.fk_action_unit_id = {P}"
def count_sub(v, up):
    if v == "old":
        return (f"(select count(h.fk_child_id) from recording_unit_hierarchy h where ru.recording_unit_id = h.fk_child_id)" if up
                else f"(select count(h.fk_parent_id) from recording_unit_hierarchy h where ru.recording_unit_id = h.fk_parent_id)")
    return (f"(select count(h.relation_link_id) from relation_link h where {LK} and h.target_id = ru.recording_unit_id)" if up
            else f"(select count(h.relation_link_id) from relation_link h where {LK} and h.source_id = ru.recording_unit_id)")
def has_no_parent_in_scope(v):
    if v == "old":
        return (f"NOT EXISTS (select p.recording_unit_id from recording_unit p join recording_unit_hierarchy h on p.recording_unit_id = h.fk_parent_id "
                f"where h.fk_child_id = ru.recording_unit_id and p.fk_action_unit_id = {P})")
    return (f"NOT EXISTS (select h.relation_link_id from relation_link h join recording_unit p on p.recording_unit_id = h.source_id "
            f"where {LK} and h.fk_action_unit_id = ru.fk_action_unit_id and h.target_id = ru.recording_unit_id and p.fk_action_unit_id = {P})")
def has_parent(v, u):
    if v == "old":
        return (f"ru.recording_unit_id IN (select c.recording_unit_id from recording_unit p join recording_unit_hierarchy h on p.recording_unit_id = h.fk_parent_id "
                f"join recording_unit c on h.fk_child_id = c.recording_unit_id where p.recording_unit_id = {u})")
    return f"EXISTS (select h.relation_link_id from relation_link h where {LK} and h.target_id = ru.recording_unit_id and h.source_id = {u})"
def parent_among(v, ids):
    if v == "old":
        return (f"ru.recording_unit_id IN (select c.recording_unit_id from recording_unit c join recording_unit_hierarchy h on c.recording_unit_id = h.fk_child_id "
                f"join recording_unit p on h.fk_parent_id = p.recording_unit_id where p.recording_unit_id IN ({lst(ids)}))")
    return f"EXISTS (select h.relation_link_id from relation_link h where {LK} and h.target_id = ru.recording_unit_id and h.source_id IN ({lst(ids)}))"
PAGE = f"ORDER BY ru.full_identifier, ru.recording_unit_id LIMIT {PS}"
def reaches_down(from_id, to_id):  # current REACHES_SQL (walks the subtree of the child)
    return (f"WITH RECURSIVE reached(kind, id) AS (SELECT CAST('RECORDING_UNIT' AS varchar(32)), CAST({from_id} AS bigint) UNION "
            f"SELECT l.target_kind, l.target_id FROM reached r JOIN relation_link l ON l.source_kind = r.kind AND l.source_id = r.id "
            f"WHERE l.fk_relation_definition_id = {DEF} AND (NOT false OR NOT l.uncertain)) SELECT EXISTS (SELECT 1 FROM reached WHERE kind = 'RECORDING_UNIT' AND id = {to_id})")
def reaches_up(from_id, to_id):  # remedy: the same question asked from the other end (ancestors of the new parent)
    return (f"WITH RECURSIVE reached(kind, id) AS (SELECT CAST('RECORDING_UNIT' AS varchar(32)), CAST({from_id} AS bigint) UNION "
            f"SELECT l.source_kind, l.source_id FROM reached r JOIN relation_link l ON l.target_kind = r.kind AND l.target_id = r.id "
            f"WHERE l.fk_relation_definition_id = {DEF}) SELECT EXISTS (SELECT 1 FROM reached WHERE kind = 'RECORDING_UNIT' AND id = {to_id})")

# --- data-dependent inputs
def ids_of(sql): return [int(x) for x in q(sql).split() if x.strip()]
matches = ids_of(f"SELECT recording_unit_id FROM recording_unit ru WHERE {SCOPE} AND lower(ru.full_identifier) LIKE lower('{SEARCH}')")
rare = ids_of(f"SELECT recording_unit_id FROM recording_unit ru WHERE {SCOPE} AND lower(ru.full_identifier) LIKE lower('{RARE}')")
def chain(u):
    out = [u]
    while True:
        r = q(f"SELECT min(fk_parent_id) FROM recording_unit_hierarchy WHERE fk_child_id = {out[-1]}")
        if not r: break
        out.append(int(r))
    return out
LEAFCHAIN = chain(LEAF)

SC = {}  # scenario -> variant -> list of (label, sql)
def add(scn, label, old, new=None):
    SC.setdefault(scn, {"old": [], "new": []})
    SC[scn]["old"].append((label, old(("old")) if callable(old) else old))
    SC[scn]["new"].append((label, (new or old)("new") if callable(new or old) else (new or old)))
def both(scn, label, f): add(scn, label, f)

for name, U in (("root", ROOT), ("mid", MID), ("leaf", LEAF)):
    s = f"a_{name}"
    both(s, "previews parents", lambda v, U=U: previews(v, "parents", [U]))
    both(s, "previews children", lambda v, U=U: previews(v, "children", [U]))
    both(s, "page across", lambda v, U=U: across(v, U))
    both(s, "count across", lambda v, U=U: across_count(v, U))

for tag, ids in (("p1", PAGE0), ("deep", OFF)):
    s = f"b_table_{tag}"
    both(s, "page (no hierarchy)", lambda v: f"SELECT ru.* FROM recording_unit ru WHERE {SCOPE} {PAGE}")
    both(s, "count scope", lambda v: f"SELECT count(*) FROM recording_unit ru WHERE {SCOPE}")
    both(s, "parent edges", lambda v, ids=ids: edges(v, ids, True))
    both(s, "child edges", lambda v, ids=ids: edges(v, ids, False))
    both(s, "count parents", lambda v, ids=ids: counts(v, ids, True))
    both(s, "count children", lambda v, ids=ids: counts(v, ids, False))
    both(s, "preview parents", lambda v, ids=ids: previews(v, "parents", ids))
    both(s, "preview children", lambda v, ids=ids: previews(v, "children", ids))
for d, up in (("parents", True), ("children", False)):
    both(f"b_sort_{d}_count", "page sorted", lambda v, up=up: f"SELECT ru.* FROM recording_unit ru WHERE {SCOPE} ORDER BY {count_sub(v, up)} DESC, ru.recording_unit_id LIMIT {PS}")
both("b_filter_parent_among", "page", lambda v: f"SELECT ru.* FROM recording_unit ru WHERE {SCOPE} AND {parent_among(v, [ROOT, 2, 3])} {PAGE}")
both("b_filter_parent_among", "count", lambda v: f"SELECT count(*) FROM recording_unit ru WHERE {SCOPE} AND {parent_among(v, [ROOT, 2, 3])}")
both("b_filter_parent_among", "no-hit filter", lambda v: f"SELECT ru.* FROM recording_unit ru WHERE {SCOPE} AND {parent_among(v, [LEAF])} {PAGE}")

# tree: roots
both("c_tree_roots", "roots page", lambda v: f"SELECT ru.* FROM recording_unit ru WHERE {SCOPE} AND {has_no_parent_in_scope(v)} {PAGE}")
both("c_tree_roots", "roots count", lambda v: f"SELECT count(*) FROM recording_unit ru WHERE {SCOPE} AND {has_no_parent_in_scope(v)}")
both("c_tree_roots", "match count (scope)", lambda v: f"SELECT count(*) FROM recording_unit ru WHERE {SCOPE}")
both("c_tree_roots", "child edges of roots", lambda v: edges(v, [ROOT], False))
both("c_tree_roots", "children in scope", lambda v: f"SELECT ru.* FROM recording_unit ru WHERE {SCOPE} AND ru.recording_unit_id IN (SELECT t FROM unnest(ARRAY(SELECT x FROM ({edges(v,[ROOT],False)}) e(p,x))) t)")
# tree: expand
for name, U in (("root", ROOT), ("mid", MID)):
    s = f"c_tree_expand_{name}"
    both(s, "children page", lambda v, U=U: f"SELECT ru.* FROM recording_unit ru WHERE {SCOPE} AND {has_parent(v, U)} {PAGE}")
    both(s, "children count", lambda v, U=U: f"SELECT count(*) FROM recording_unit ru WHERE {SCOPE} AND {has_parent(v, U)}")
    both(s, "has-children edges (page)", lambda v, U=U: edges(v, list(range(U * 14, U * 14 + 14)) if SCALE == "big" else list(range(U * 5, U * 5 + 5)), False))
    both(s, "descendants count", lambda v, U=U: descendants(v, U))
# tree: search (closure level by level, as HierarchyTreeQuery does) and the one-shot closure
for name, M in (("many", matches), ("rare", rare)):
    s = f"c_tree_search_{name}"
    # level by level: frontier parent edges, as HierarchyTreeQuery.ancestorClosureInScope
    fr, seen = set(M), set(M)
    lvl = 0
    while fr and lvl < 8:
        e = q(edges("old", sorted(fr), True)).split()
        parents = {int(x.split("|")[1]) for x in e}
        parents -= seen
        both(s, f"level {lvl} parent edges ({len(fr)} ids)", lambda v, F=sorted(fr): edges(v, F, True))
        if not parents: break
        both(s, f"level {lvl} parents in scope", lambda v, PS=sorted(parents): f"SELECT ru.recording_unit_id FROM recording_unit ru WHERE {SCOPE} AND ru.recording_unit_id IN ({lst(PS)})")
        seen |= parents; fr = parents; lvl += 1
    cl = sorted(seen)
    both(s, "roots in closure (page)", lambda v, cl=cl: f"SELECT ru.* FROM recording_unit ru WHERE {SCOPE} AND {has_no_parent_in_scope(v)} AND ru.recording_unit_id IN ({lst(cl)}) {PAGE}")
    both(s, "has-children edges of page", lambda v: edges(v, [ROOT], False))
# filter path: ancestors of the matches. old = one recursive query; new = level by level (RecordingUnitHierarchy.ancestorClosure)
for name, M in (("many", matches), ("rare", rare)):
    s = f"b_filter_ancestors_{name}"
    SC[s] = {"old": [("closure, one recursive query", closure("old", M))], "new": []}
    fr, seen, lvl = set(M), set(M), 0
    while fr and lvl < 8:
        SC[s]["new"].append((f"level {lvl} parent edges ({len(fr)} ids)", edges("new", sorted(fr), True)))
        e = q(edges("old", sorted(fr), True)).split()
        parents = {int(x.split("|")[1]) for x in e} - seen
        seen |= parents; fr = parents; lvl += 1
# breadcrumb: one query per ancestor level (as EntityBreadcrumbsService does) vs one recursive query
def crumb_level(v, u):
    if v == "old":
        return f"select p.recording_unit_id from recording_unit r join recording_unit_hierarchy h on r.recording_unit_id = h.fk_child_id join recording_unit p on p.recording_unit_id = h.fk_parent_id where r.recording_unit_id = {u} order by p.recording_unit_id"
    return f"SELECT l.source_id FROM relation_link l WHERE l.fk_relation_definition_id = {DEF} AND l.target_kind = {RU} AND l.source_kind = {RU} AND l.target_id = {u} ORDER BY l.source_id"
for i, u in enumerate(LEAFCHAIN):
    both("d_breadcrumb_per_level", f"level {i} (unit {u})", lambda v, u=u: crumb_level(v, u))
both("d_breadcrumb_recursive", "one recursive query", lambda v: closure(v, [LEAF]))
both("d_detail_counts", "children count (fiche)", lambda v: counts(v, [MID], False))

# writes (cycle check) — measured on the relation side; old = ancestor closure of the new parent (HierarchyCycleGuard)
SC["e_cycle_leaf_under_new_parent"] = {"old": [("guard: ancestors of new parent", closure("old", [NEWPARENT]))],
    "new": [("REACHES (down from the child)", reaches_down(LEAF, NEWPARENT))]}
SC["e_cycle_subtree2_under_new_parent"] = {"old": [("guard: ancestors of new parent", closure("old", [NEWPARENT]))],
    "new": [("REACHES (down from the child)", reaches_down(SUB, NEWPARENT))]}
SC["e_cycle_root_under_new_unit"] = {"old": [("guard: ancestors of new parent", closure("old", [NEWPARENT]))],
    "new": [("REACHES (down from the child = root)", reaches_down(ROOT, NEWPARENT))]}
SC["e_cycle_remedy_upward"] = {"old": [("guard: ancestors of new parent", closure("old", [NEWPARENT]))],
    "new": [("REACHES upward (ancestors of the new parent)", reaches_up(NEWPARENT, ROOT))]}

def parse(runs):
    ts = []
    for p in runs:
        pl = re.search(r"Planning Time: ([\d.]+) ms", p); ex = re.search(r"Execution Time: ([\d.]+) ms", p)
        if pl and ex: ts.append(float(pl.group(1)) + float(ex.group(1)))
    return ts

def split(out):
    plans, cur, buf = [], None, []
    for line in out.splitlines():
        if line.startswith("@@"):
            if cur is not None: plans.append("\n".join(buf))
            cur = 1; buf = []
        else: buf.append(line)
    if cur is not None: plans.append("\n".join(buf))
    return plans

def run(sql_list):
    res = {}
    for i, (label, sql) in enumerate(sql_list):
        probe = split(psql(f"\\echo @@\nEXPLAIN (ANALYZE, BUFFERS) {sql};\n"))
        t0 = parse(probe)
        first = t0[0] if t0 else None
        reps = 5 if (first is not None and first < 3000) else (1 if first is not None and first > 20000 else 2)
        runs = split(psql("".join(f"\\echo @@\nEXPLAIN (ANALYZE, BUFFERS) {sql};\n" for _ in range(reps))))
        ts = parse(runs)
        res[i] = (statistics.median(ts) if ts else first, (runs or probe)[-1])
    return res

results = {}
plans_out = []
for scn, var in SC.items():
    results[scn] = {}
    for v in ("old", "new"):
        r = run(var[v])
        results[scn][v] = [(var[v][i][0], r[i][0]) for i in range(len(var[v]))]
        for i in range(len(var[v])):
            plans_out.append((scn, v, var[v][i][0], r[i][1]))
json.dump(results, open(f"{HERE}/results_{SCALE}_{PS}.json", "w"), indent=1)
with open(f"{HERE}/plans_{SCALE}_{PS}.txt", "w") as f:
    for scn, v, label, plan in plans_out:
        f.write(f"##### {scn} | {v} | {label}\n{plan}\n\n")
print("matches", len(matches), "rare", len(rare), "chain", LEAFCHAIN)
for scn, d in results.items():
    to = sum(t or 0 for _, t in d["old"]); tn = sum(t or 0 for _, t in d["new"])
    print(f"{scn:38s} stmts {len(d['old']):2d}  before {to:9.2f} ms   after {tn:9.2f} ms   x{(tn/to if to else 0):.2f}")
