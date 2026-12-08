#!/usr/bin/env python3
"""
Importe par l'API la feuille « relation » d'un inventaire détaillé d'opération dans un projet SIAMOIS.

  antérieure à / postérieure à      -> stratigraphie, ordre (champ -328, depuis l'UE postérieure)
  synchrone de / équivalente à / égale à -> stratigraphie, synchronisme (champ -330)
  est englobée par une UE (EA, ES, état) -> hiérarchie parent / enfant
  est englobée par une phase        -> rattachement de l'UE à la phase (champ -324)

Sans --apply, rien n'est écrit. Sans --project, le fichier est seulement analysé (aucun appel à l'API).
Le fichier source n'est que lu. Le script peut être relancé : un lien déjà présent est compté comme tel.

Connexion : variable SIAMOIS_TOKEN, ou --email (le mot de passe est demandé au clavier).
"""
import argparse
import collections
import getpass
import json
import os
import re
import sys
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
import zipfile
import xml.etree.ElementTree as ET

ORDER_FIELD, SYNCHRONY_FIELD, UE_PHASES_FIELD = -328, -330, -324
ANTERIOR_CODE, SYNCHRONOUS_CODE = "SIARU.STRATI.ANTERIOR", "SIARU.STRATI.SYNCHRONOUS"
PAGE = 200

# type du fichier -> libellés acceptés pour le qualificatif, le premier étant celui attendu
SYNCHRONOUS = {
    "synchrone de": ["synchrone de"],
    "équivalente à": ["équivalente à", "équivalent à"],
    "égale à": ["égale à", "égal à"],
}
POSTERIOR_QUALIFIER = ["postérieure à", "postérieur à"]

NS = "{http://schemas.openxmlformats.org/spreadsheetml/2006/main}"
REL_ID = "{http://schemas.openxmlformats.org/officeDocument/2006/relationships}id"


def norm(text):
    text = unicodedata.normalize("NFKD", text or "")
    text = "".join(c for c in text if not unicodedata.combining(c))
    return " ".join(text.replace("’", "'").split()).lower()


def read_sheet(path, name):
    """Lignes d'une feuille xlsx, en dictionnaires en-tête -> texte (bibliothèque standard seulement)."""
    with zipfile.ZipFile(path) as z:
        shared = []
        if "xl/sharedStrings.xml" in z.namelist():
            for item in ET.fromstring(z.read("xl/sharedStrings.xml")).findall(NS + "si"):
                shared.append("".join(t.text or "" for t in item.iter(NS + "t")))
        targets = {r.get("Id"): r.get("Target") for r in ET.fromstring(z.read("xl/_rels/workbook.xml.rels"))}
        sheet = next((s for s in ET.fromstring(z.read("xl/workbook.xml")).find(NS + "sheets")
                      if s.get("name") == name), None)
        if sheet is None:
            sys.exit(f"Feuille « {name} » absente de {path}")
        target = targets[sheet.get(REL_ID)].lstrip("/")
        target = target if target.startswith("xl/") else "xl/" + target
        rows = []
        for row in ET.fromstring(z.read(target)).iter(NS + "row"):
            cells = {}
            for c in row.findall(NS + "c"):
                column = 0
                for letter in re.match(r"[A-Z]+", c.get("r")).group():
                    column = column * 26 + ord(letter) - 64
                value, kind = c.find(NS + "v"), c.get("t")
                if kind == "inlineStr":
                    text = "".join(t.text or "" for t in c.iter(NS + "t"))
                elif value is None:
                    continue
                else:
                    text = shared[int(value.text)] if kind == "s" else value.text
                if text.strip():
                    cells[column] = text.strip()
            rows.append(cells)
    header = rows[0]
    return [(number, {header[k]: v for k, v in r.items() if k in header})
            for number, r in enumerate(rows[1:], start=2) if r]


def plan(rows):
    """Les liens à créer, sans doublon : une relation écrite dans les deux sens n'en donne qu'un."""
    links, problems = collections.OrderedDict(), []
    for number, row in rows:
        first, kind, second = row.get("code_UE1"), norm(row.get("type_relation_UE")), row.get("code_UE2")
        if not first or not second:
            problems.append(f"ligne {number} : code d'UE manquant")
            continue
        synchronous = next((k for k in SYNCHRONOUS if norm(k) == kind), None)
        if kind == norm("postérieure à"):
            key = ("order", first, second)
        elif kind == norm("antérieure à"):
            key = ("order", second, first)
        elif synchronous:
            key = (synchronous,) + tuple(sorted((first, second)))
        elif kind == norm("est englobée par"):
            key = ("phase" if "_PHASE_" in second else "hierarchy", first, second)
        else:
            problems.append(f"ligne {number} : type de relation inconnu « {row.get('type_relation_UE')} »")
            continue
        links.setdefault(key, number)
    return links, problems


class Api:
    def __init__(self, url, token, email):
        self.url, self.token, self.email, self.password = url.rstrip("/"), token, email, None
        if not token:
            if not email:
                sys.exit("Donnez SIAMOIS_TOKEN ou --email")
            self.password = getpass.getpass(f"Mot de passe de {email} : ")
            self.login()

    def login(self):
        status, body = self.send("POST", "/api/v1/auth/login", {"email": self.email, "password": self.password})
        if status != 200:
            sys.exit(f"Connexion refusée ({status})")
        self.token = body["accessToken"]

    def send(self, method, path, body=None):
        request = urllib.request.Request(self.url + path, method=method,
                                         data=None if body is None else json.dumps(body).encode())
        request.add_header("Content-Type", "application/json")
        request.add_header("Accept-Language", "fr")
        if self.token and not path.endswith("/auth/login"):
            request.add_header("Authorization", "Bearer " + self.token)
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                raw = response.read()
                return response.status, json.loads(raw) if raw else None
        except urllib.error.HTTPError as error:
            return error.code, error.read().decode(errors="replace")[:300]

    def call(self, method, path, body=None):
        status, answer = self.send(method, path, body)
        if status == 401 and self.password:
            self.login()
            status, answer = self.send(method, path, body)
        return status, answer

    def get(self, path):
        status, body = self.call("GET", path)
        if status != 200:
            sys.exit(f"GET {path} : {status} {body}")
        return body

    def pages(self, path):
        offset = 0
        while True:
            data = self.get(f"{path}?offset={offset}&limit={PAGE}&sort=id:asc")["data"]
            yield from data
            if len(data) < PAGE:
                return
            offset += PAGE


def ids_by_code(resources, *properties):
    ids = collections.defaultdict(set)
    for resource in resources:
        for prop in properties:
            if resource.get(prop):
                ids[resource[prop]].add(int(resource["id"]))
    return ids


def concepts_by_label(api, project, field_code):
    query = urllib.parse.urlencode({"fieldCode": field_code, "limit": PAGE})
    found = {}
    for concept in api.get(f"/api/v1/projects/{project}/concepts?{query}")["data"]:
        for label in [concept.get("resolvedLabel"), concept.get("prefLabel")] + (concept.get("altLabels") or []):
            if label:
                found.setdefault(norm(label), int(concept["id"]))
    return found


def request_of(key, ids, qualifiers):
    """La requête qui crée un lien : (chemin, corps)."""
    kind, first, second = key
    if kind == "hierarchy":
        return f"/api/v1/recording-units/{ids[second]}/children", {"relatedRecordingUnitId": ids[first]}
    other_type = "phases" if kind == "phase" else "recording-units"
    field = {"order": ORDER_FIELD, "phase": UE_PHASES_FIELD}.get(kind, SYNCHRONY_FIELD)
    body = {"field": field,
            "record": {"resourceType": "recording-units", "resourceId": ids[first]},
            "other": {"resourceType": other_type, "resourceId": ids[second]}}
    if qualifiers.get(kind):
        body["qualifier"] = qualifiers[kind]
    return "/api/v1/relation-links", body


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("file")
    parser.add_argument("--project", help="identifiant du projet")
    parser.add_argument("--url", default="http://localhost:8099/siamois", help="adresse de SIAMOIS (défaut : %(default)s)")
    parser.add_argument("--email")
    parser.add_argument("--apply", action="store_true", help="écrire les liens")
    parser.add_argument("--without-qualifier", action="store_true",
                        help="créer les liens dont le qualificatif manque au thésaurus, sans qualificatif")
    args = parser.parse_args()
    if args.apply and not args.project:
        parser.error("--apply demande --project")

    links, problems = plan(read_sheet(args.file, "relation"))
    print("Liens à créer :", dict(collections.Counter(k[0] for k in links)), f"- total {len(links)}")
    for problem in problems:
        print("  " + problem)
    if not args.project:
        return

    api = Api(args.url, os.environ.get("SIAMOIS_TOKEN"), args.email)
    base = f"/api/v1/projects/{args.project}"
    units = ids_by_code(api.pages(base + "/recording-units"), "fullIdentifier")
    phases = ids_by_code(api.pages(base + "/phases"), "identifier")

    anterior = concepts_by_label(api, args.project, ANTERIOR_CODE)
    synchronous = concepts_by_label(api, args.project, SYNCHRONOUS_CODE)
    wanted = {"order": (anterior, POSTERIOR_QUALIFIER)}
    wanted.update({kind: (synchronous, labels) for kind, labels in SYNCHRONOUS.items()})
    qualifiers, missing = {}, []
    for kind, (concepts, labels) in wanted.items():
        qualifiers[kind] = next((concepts[norm(label)] for label in labels if norm(label) in concepts), None)
        if qualifiers[kind] is None:
            missing.append(kind)
            print(f"Qualificatif absent du thésaurus : « {labels[0]} »")

    codes, skipped, failures, done = {**units, **phases}, collections.Counter(), collections.defaultdict(list), 0
    existing = 0
    for key, number in links.items():
        kind, first, second = key
        if kind in missing and not args.without_qualifier:
            skipped["qualificatif absent"] += 1
            continue
        unknown = [code for code in (first, second) if len(codes.get(code, ())) != 1]
        if unknown:
            skipped["fiche introuvable ou en double"] += 1
            failures["fiche introuvable ou en double"].append(f"ligne {number} : {', '.join(unknown)}")
            continue
        path, body = request_of(key, {code: next(iter(codes[code])) for code in (first, second)}, qualifiers)
        if not args.apply:
            done += 1
            continue
        status, answer = api.call("POST", path, body)
        if status in (200, 201, 204):
            done += 1
        elif status == 409 and re.search(r"exist|déjà", str(answer), re.I):
            existing += 1
        else:
            failures[f"refus {status}"].append(f"ligne {number} : {first} / {second} : {answer}")
        if (done + existing) % 200 == 0:
            print(f"  … {done + existing}")

    print(("Créés" if args.apply else "À blanc, prêts à créer") + f" : {done}")
    if existing:
        print(f"Déjà présents : {existing}")
    for reason, count in skipped.items():
        print(f"Laissés de côté ({reason}) : {count}")
    for reason, lines in failures.items():
        print(f"{reason} : {len(lines)}")
        for line in lines[:10]:
            print("  " + line)


if __name__ == "__main__":
    main()
