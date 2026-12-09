#!/usr/bin/env python3
"""
Envoie par l'API les géométries d'un GeoPackage d'opération dans un projet SIAMOIS.

  couche « projet »   -> emprise du projet
  couche « uo_poly »  -> géométrie de l'UE <code OA>_<typuopoly>_<numuopoly>

Seules les correspondances exactes sont envoyées. La couche « ut_poly » n'est pas importée : ses numéros
ne désignent pas des UE. Plusieurs polygones d'une même UE forment un seul MultiPolygon. Les coordonnées
sont envoyées telles quelles, avec le SRID de la couche. Une géométrie déjà présente n'est pas remplacée.

Sans --apply, rien n'est écrit. Sans --project, le fichier est seulement analysé (aucun appel à l'API).
Le fichier source n'est que lu.

Connexion : variable SIAMOIS_TOKEN, ou --email (le mot de passe est demandé au clavier).
"""
import argparse
import collections
import os
import pathlib
import sqlite3
import struct
import sys

from import_relations import Api, ids_by_code

ENVELOPE_SIZES = {0: 0, 1: 32, 2: 48, 3: 48, 4: 64}


def wkb_polygons(data, offset=0):
    """Les polygones d'un WKB Polygon ou MultiPolygon, en 2D : (polygones, position de fin)."""
    order = "<" if data[offset] == 1 else ">"
    kind = struct.unpack_from(order + "I", data, offset + 1)[0]
    offset += 5
    base, dimensions = kind % 1000, {0: 2, 1: 3, 2: 3, 3: 4}[kind // 1000]

    def count():
        nonlocal offset
        value = struct.unpack_from(order + "I", data, offset)[0]
        offset += 4
        return value

    if base == 6:
        polygons = []
        for _ in range(count()):
            part, offset = wkb_polygons(data, offset)
            polygons += part
        return polygons, offset
    if base != 3:
        raise ValueError(f"géométrie WKB de type {kind} non prise en charge")
    rings = []
    for _ in range(count()):
        ring = []
        for _ in range(count()):
            ring.append(list(struct.unpack_from(order + "2d", data, offset)))
            offset += 8 * dimensions
        rings.append(ring)
    return [rings], offset


def gpkg_polygons(blob):
    """Les polygones d'une géométrie GeoPackage (en-tête « GP » suivi du WKB)."""
    if blob[:2] != b"GP":
        raise ValueError("géométrie GeoPackage illisible")
    return wkb_polygons(blob, 8 + ENVELOPE_SIZES[(blob[3] >> 1) & 7])[0]


def read_layers(path):
    """(code d'OA, géométrie de l'emprise, géométries par identifiant d'UE) d'un GeoPackage, en lecture seule."""
    uri = pathlib.Path(path).resolve().as_uri() + "?mode=ro&immutable=1"
    database = sqlite3.connect(uri, uri=True)

    def srid(layer):
        row = database.execute("select srs_id from gpkg_geometry_columns where table_name = ?", (layer,)).fetchone()
        if not row:
            sys.exit(f"Couche « {layer} » absente de {path}")
        return row[0]

    def geometry(layer, polygons):
        return {"type": "MultiPolygon", "srid": srid(layer), "coordinates": polygons}

    projects = database.execute("select numoa, geom from projet where geom is not null").fetchall()
    codes = {str(code).strip() for code, _ in projects}
    if len(codes) != 1:
        sys.exit("La couche « projet » doit porter un seul numéro d'opération")
    code = codes.pop()
    footprint = geometry("projet", [p for _, blob in projects for p in gpkg_polygons(blob)])

    units = collections.OrderedDict()
    query = "select typuopoly, numuopoly, geom from uo_poly where geom is not null order by fid"
    for kind, number, blob in database.execute(query):
        identifier = f"{code}_{str(kind).strip()}_{str(number).strip()}"
        units.setdefault(identifier, []).extend(gpkg_polygons(blob))
    return code, footprint, {key: geometry("uo_poly", value) for key, value in units.items()}


def resource(answer):
    return answer.get("data", answer) if isinstance(answer, dict) else {}


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("file")
    parser.add_argument("--project", help="identifiant du projet")
    parser.add_argument("--url", default="http://localhost:8099/siamois", help="adresse de SIAMOIS (défaut : %(default)s)")
    parser.add_argument("--email")
    parser.add_argument("--apply", action="store_true", help="écrire les géométries")
    args = parser.parse_args()
    if args.apply and not args.project:
        parser.error("--apply demande --project")

    code, footprint, units = read_layers(args.file)
    print(f"Opération {code} : 1 emprise, {len(units)} UE avec géométrie (SRID {footprint['srid']})")
    if not args.project:
        return

    api = Api(args.url, os.environ.get("SIAMOIS_TOKEN"), args.email)
    ids = ids_by_code(api.pages(f"/api/v1/projects/{args.project}/recording-units"), "fullIdentifier")

    targets = [("emprise du projet", f"/api/v1/projects/{args.project}", footprint)]
    unknown = []
    for identifier, geom in units.items():
        if len(ids.get(identifier, ())) != 1:
            unknown.append(identifier)
            continue
        targets.append((identifier, f"/api/v1/recording-units/{next(iter(ids[identifier]))}", geom))

    done, present, failures = 0, 0, []
    for number, (label, path, geom) in enumerate(targets, start=1):
        if resource(api.get(path)).get("geom"):
            present += 1
        elif not args.apply:
            done += 1
        else:
            status, answer = api.call("PATCH", path, {"geom": geom})
            if status in (200, 204):
                done += 1
            else:
                failures.append(f"{label} : {status} {answer}")
        if number % 50 == 0:
            print(f"  … {number} / {len(targets)}")

    print(("Écrites" if args.apply else "À blanc, prêtes à écrire") + f" : {done}")
    if present:
        print(f"Déjà renseignées, laissées en place : {present}")
    if unknown:
        print(f"UE introuvables ou en double : {len(unknown)} : {', '.join(unknown[:10])}")
    if failures:
        print(f"Refus : {len(failures)}")
        for line in failures[:10]:
            print("  " + line)


if __name__ == "__main__":
    main()
