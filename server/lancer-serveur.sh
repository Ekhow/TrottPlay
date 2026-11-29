#!/usr/bin/env bash
# Lance le serveur de routage TrottPlay (Linux / macOS).
# Au premier lancement : télécharge GraphHopper et la carte d'Île-de-France,
# puis calcule le graphe (5 à 15 minutes). Les lancements suivants sont rapides.
# Prérequis : Java 17 ou plus récent.
set -euo pipefail
cd "$(dirname "$0")"

GH_VERSION=11.1
JAR="data/graphhopper-web-${GH_VERSION}.jar"
CARTE="data/ile-de-france-latest.osm.pbf"
mkdir -p data

if [ ! -f "$JAR" ]; then
  echo "Téléchargement de GraphHopper ${GH_VERSION}..."
  curl -fL --retry 5 -o "$JAR" "https://repo1.maven.org/maven2/com/graphhopper/graphhopper-web/${GH_VERSION}/graphhopper-web-${GH_VERSION}.jar"
fi

if [ ! -f "$CARTE" ]; then
  echo "Téléchargement de la carte Île-de-France (environ 300 Mo)..."
  curl -fL --retry 5 -o "$CARTE" "https://download.geofabrik.de/europe/france/ile-de-france-latest.osm.pbf"
fi

echo "Démarrage du serveur sur le port 8989..."
exec java -Xmx6g -jar "$JAR" server config.yml
