#!/usr/bin/env python3
"""Vérifie que les itinéraires calculés respectent les règles de sécurité TrottPlay.

Utilisation : python3 verifier_itineraires.py http://localhost:8989 tests/trajets.json [--cle CLE]

Pour chaque trajet, on demande un itinéraire au serveur puis on contrôle chaque
tronçon : pas d'autoroute, pas de voie rapide, pas de trottoir ni d'escalier,
et aucune route ouverte aux voitures limitée à plus de 50 km/h.
Le script s'arrête avec une erreur si une règle est violée.
"""
import json
import sys
import urllib.request

INTERDITS = {"motorway", "trunk", "steps"}
SANS_VOITURES = {"cycleway", "footway", "path", "pedestrian", "bridleway", "steps"}


def demander(serveur, depart, arrivee, cle=None):
    corps = json.dumps({
        "points": [[depart[1], depart[0]], [arrivee[1], arrivee[0]]],
        "profile": "trottinette",
        "details": ["road_class", "max_speed", "bike_average_speed"],
        "points_encoded": False,
    }).encode()
    entetes = {"Content-Type": "application/json"}
    if cle:
        entetes["X-TrottPlay-Key"] = cle
    req = urllib.request.Request(serveur + "/route", data=corps, headers=entetes)
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.load(r)["paths"][0]


def segments(details, cle):
    """Transforme [[debut, fin, valeur], ...] en dict index_point -> valeur."""
    out = {}
    for debut, fin, valeur in details.get(cle, []):
        for i in range(debut, fin):
            out[i] = valeur
    return out


def verifier(chemin):
    coords = chemin["points"]["coordinates"]
    classes = segments(chemin["details"], "road_class")
    vitesses = segments(chemin["details"], "max_speed")
    poussee = segments(chemin["details"], "bike_average_speed")
    problemes = []
    for i in range(len(coords) - 1):
        classe = classes.get(i)
        vmax = vitesses.get(i)
        lon, lat = coords[i][0], coords[i][1]
        if classe in INTERDITS:
            problemes.append(f"voie interdite ({classe}) vers {lat:.5f},{lon:.5f}")
        elif classe in ("footway", "pedestrian") and (poussee.get(i) or 0) <= 8:
            problemes.append(f"trottoir/zone piétonne vers {lat:.5f},{lon:.5f}")
        elif classe not in SANS_VOITURES and vmax is not None and vmax > 50:
            problemes.append(f"route à {vmax:.0f} km/h ({classe}) vers {lat:.5f},{lon:.5f}")
    return problemes


def resume(chemin):
    total = chemin["distance"]
    parts = {}
    coords = chemin["points"]["coordinates"]
    for debut, fin, valeur in chemin["details"].get("road_class", []):
        # distance approximative par type de voie
        d = 0.0
        for i in range(debut, fin):
            (x1, y1), (x2, y2) = coords[i][:2], coords[i + 1][:2]
            d += (((x2 - x1) * 73000) ** 2 + ((y2 - y1) * 111000) ** 2) ** 0.5
        parts[valeur] = parts.get(valeur, 0) + d
    lignes = ", ".join(f"{k} {v / max(total, 1) * 100:.0f} %" for k, v in
                       sorted(parts.items(), key=lambda kv: -kv[1]))
    return f"{total / 1000:.1f} km, {chemin['time'] / 60000:.0f} min ; {lignes}"


def main():
    serveur, fichier = sys.argv[1].rstrip("/"), sys.argv[2]
    cle = sys.argv[4] if len(sys.argv) > 4 and sys.argv[3] == "--cle" else None
    trajets = json.load(open(fichier, encoding="utf-8"))["trajets"]
    echec = False
    for t in trajets:
        try:
            chemin = demander(serveur, t["depart"], t["arrivee"], cle)
        except Exception as e:  # serveur injoignable ou aucun itinéraire sûr
            print(f"ÉCHEC  {t['nom']} : pas d'itinéraire ({e})")
            echec = True
            continue
        problemes = verifier(chemin)
        attendu = t.get("doit_contenir")
        if attendu and attendu not in segments(chemin["details"], "road_class").values():
            problemes.append(f"l'itinéraire n'utilise pas « {attendu} »")
        statut = "OK    " if not problemes else "ÉCHEC "
        print(f"{statut}{t['nom']} : {resume(chemin)}")
        for p in problemes[:10]:
            print(f"        - {p}")
        echec = echec or bool(problemes)
    sys.exit(1 if echec else 0)


if __name__ == "__main__":
    main()
