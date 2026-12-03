#!/usr/bin/env python3
"""HTTP bench of the recording-unit endpoints. usage: bench_http.py LABEL [PORT] [PROJECT] [N]"""
import json, statistics, sys, time, urllib.request
label = sys.argv[1]; port = sys.argv[2] if len(sys.argv) > 2 else "8199"
proj = sys.argv[3] if len(sys.argv) > 3 else "2"; N = int(sys.argv[4]) if len(sys.argv) > 4 else 15
base = f"http://localhost:{port}/siamois/api/v1"
def login():
    r = urllib.request.Request(base + "/auth/login", json.dumps({"email": "admin@siamois.fr", "password": "admin"}).encode(), {"Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(r))["accessToken"]
tok = login()
P = f"/projects/{proj}/recording-units"
SC = [
 ("a1 liste creationTime l=100", f"{P}?limit=100"),
 ("a2 liste creationTime l=200", f"{P}?limit=200"),
 ("b1 arbre racines l=100", f"{P}?limit=100&tree=true"),
 ("b2 arbre racines l=200", f"{P}?limit=200&tree=true"),
 ("c1 enfants d'une UE (arbre) l=100", "/recording-units/30001/children?tree=true&limit=100"),
 ("c2 enfants d'une UE (liste) l=100", "/recording-units/30001/children?limit=100"),
 ("d1 tri parentsCount l=100", f"{P}?limit=100&sort=parentsCount:desc"),
 ("d2 tri childrenCount l=100", f"{P}?limit=100&sort=childrenCount:desc"),
 ("e1 recherche + arbre l=100", f"{P}?limit=100&tree=true&search=12"),
 ("f1 fiche UE 30001", "/recording-units/30001"),
 ("f2 fiche UE 30001 counts", "/recording-units/30001?counts=parents&counts=children"),
]
def get(u):
    global tok
    r = urllib.request.Request(base + u, headers={"Authorization": "Bearer " + tok})
    t = time.perf_counter()
    try:
        b = urllib.request.urlopen(r).read(); code = 200
    except urllib.error.HTTPError as e:
        b = e.read(); code = e.code
    return code, (time.perf_counter() - t) * 1000, len(b)
res = {}
for name, u in SC:
    for _ in range(3): get(u)
    ts = []; code = 0; size = 0
    for _ in range(N):
        code, ms, size = get(u); ts.append(ms)
        if code == 401: tok = login()
    ts.sort()
    res[name] = dict(code=code, median=statistics.median(ts), p95=ts[int(len(ts) * .95) - 1], bytes=size)
    print(f"{label:7} {name:38} {code} med {res[name]['median']:7.1f} ms  p95 {res[name]['p95']:7.1f} ms  {size:7d} B", flush=True)
json.dump(res, open(f"/private/tmp/claude-501/s/696406047161/scratchpad/http_{label}.json", "w"), indent=1)
