#!/usr/bin/env python3
"""Télécharge par l'API v1 tout ce qu'un compte voit d'un projet SIAMOIS : le projet, ses UE, son mobilier, ses phases,
ses contenants, ses études et ses documents (listes paginées), puis, si DETAILS = True, la fiche complète de chaque
élément (toutes les réponses de champs) et, pour les UE, ses relations. Un fichier JSON par ressource.

Python 3 standard, aucune dépendance : python3 scripts/siphon_project.py
"""
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

# ----------------------------------------------------------------------------- paramètres
BASE_URL = "http://localhost:8080"      # racine de SIAMOIS, sans /api/v1 (ajouter le contexte s'il y en a un)
EMAIL = "utilisateur@exemple.fr"        # compte (l'identifiant de connexion est l'email)
PASSWORD = "mot-de-passe"
PROJECT_ID = 1                          # id du projet (visible dans l'URL de sa fiche)
OUT_DIR = "siphon-projet"               # dossier de sortie
DETAILS = True                          # True : une requête de plus par fiche, avec tous les champs
PAGE_SIZE = 200                         # éléments par page de liste
LANG = "fr"                             # Accept-Language : libellés des champs et des concepts
PAUSE = 0.0                             # secondes entre deux requêtes, pour ménager le serveur
RESOURCES = ["recording-units", "finds", "phases", "containers", "studies", "documents"]
# ----------------------------------------------------------------------------------------

DETAIL_PATH = {"recording-units": "recording-units", "finds": "finds", "phases": "phases",
               "containers": "containers", "studies": "studies", "documents": "documents"}
API = BASE_URL.rstrip("/") + "/api/v1"
token = None


def request(method, path, body=None, query=None, retry=True):
    """Un appel JSON ; se reconnecte une fois si le jeton a expiré."""
    global token
    url = API + path + ("?" + urllib.parse.urlencode(query) if query else "")
    headers = {"Accept": "application/json", "Accept-Language": LANG}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = None
    if body is not None:
        data = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            raw = r.read()
            return json.loads(raw) if raw else None
    except urllib.error.HTTPError as e:
        if e.code == 401 and retry and path != "/auth/login":
            login()
            return request(method, path, body, query, retry=False)
        sys.exit(f"{method} {url} -> HTTP {e.code} : {e.read().decode(errors='replace')[:300]}")
    except urllib.error.URLError as e:
        sys.exit(f"{url} : {e.reason}")


def login():
    global token
    token = None
    res = request("POST", "/auth/login", {"email": EMAIL, "password": PASSWORD})
    token = res["accessToken"]
    print(f"Connecté en tant que {res.get('user', {}).get('email', EMAIL)}")


def pages(path):
    """Toutes les lignes d'une liste paginée (offset / limit)."""
    rows, offset = [], 0
    while True:
        page = request("GET", path, query={"offset": offset, "limit": PAGE_SIZE})
        data = page["data"] if isinstance(page, dict) else page
        rows += data
        total = (page.get("meta") or {}).get("total") if isinstance(page, dict) else None
        print(f"  {path} : {len(rows)}" + (f" / {total}" if total is not None else ""), end="\r")
        offset += PAGE_SIZE
        if len(data) < PAGE_SIZE or (total is not None and len(rows) >= total):
            break
        time.sleep(PAUSE)
    print()
    return rows


def save(name, content):
    path = os.path.join(OUT_DIR, name)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(content, f, ensure_ascii=False, indent=1)


def identifier_of(item):
    return item.get("id") or item.get("resourceId")


def main():
    login()
    save("project.json", request("GET", f"/projects/{PROJECT_ID}"))
    summary = {}
    for resource in RESOURCES:
        print(resource)
        rows = pages(f"/projects/{PROJECT_ID}/{resource}")
        save(f"{resource}.json", rows)
        summary[resource] = len(rows)
        if not DETAILS:
            continue
        details = []
        for i, row in enumerate(rows, 1):
            rid = identifier_of(row)
            detail = request("GET", f"/{DETAIL_PATH[resource]}/{rid}")
            if resource == "recording-units":
                detail = {"fiche": detail, "relations": request("GET", f"/recording-units/{rid}/relations")}
            details.append(detail)
            print(f"  fiches : {i} / {len(rows)}", end="\r")
            time.sleep(PAUSE)
        print()
        save(f"details/{resource}.json", details)
    save("summary.json", summary)
    print("Terminé :", summary, "->", os.path.abspath(OUT_DIR))


if __name__ == "__main__":
    main()
