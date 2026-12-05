#!/usr/bin/env bash
# Démarre GraphHopper sur une carte donnée, puis vérifie des trajets.
# Utilisation : tests/tester.sh <carte .osm ou .pbf> <fichier de trajets .json>
# Exemple rapide : tests/tester.sh tests/carte-mini.osm tests/trajets-mini.json
set -euo pipefail
cd "$(dirname "$0")/.."

CARTE="$1"
TRAJETS="$2"
GH_VERSION=11.1
JAR="data/graphhopper-web-${GH_VERSION}.jar"
TRAVAIL="data/test-$(basename "$CARTE" | cut -d. -f1)"

mkdir -p data
[ -f "$JAR" ] || curl -fL --retry 5 -o "$JAR" \
  "https://repo1.maven.org/maven2/com/graphhopper/graphhopper-web/${GH_VERSION}/graphhopper-web-${GH_VERSION}.jar"

# Même configuration que le vrai serveur, seuls la carte et le dossier changent.
rm -rf "$TRAVAIL" && mkdir -p "$TRAVAIL"
sed -e "s#^  datareader.file: .*#  datareader.file: $(realpath "$CARTE")#" \
    -e "s#^  graph.location: .*#  graph.location: $(realpath "$TRAVAIL")/graph#" \
    -e "s#^  custom_models.directory: .*#  custom_models.directory: $(realpath profils)#" \
    config.yml > "$TRAVAIL/config.yml"

java -Xmx6g -jar "$JAR" server "$TRAVAIL/config.yml" > "$TRAVAIL/serveur.log" 2>&1 &
PID=$!
trap 'kill $PID 2>/dev/null || true' EXIT

echo "Calcul du graphe en cours..."
for i in $(seq 1 360); do
  if curl -sf http://localhost:8989/info > /dev/null; then break; fi
  if ! kill -0 $PID 2>/dev/null; then echo "Le serveur s'est arrêté :"; tail -30 "$TRAVAIL/serveur.log"; exit 1; fi
  sleep 5
done

python3 tests/verifier_itineraires.py http://localhost:8989 "$TRAJETS"
