@echo off
REM Lance le serveur de routage TrottPlay (Windows).
REM Premier lancement : telecharge GraphHopper et la carte, puis calcule le graphe (5 a 15 min).
REM Prerequis : Java 17 ou plus recent.
cd /d "%~dp0"
set GH_VERSION=11.1
if not exist data mkdir data
if not exist data\graphhopper-web-%GH_VERSION%.jar (
  echo Telechargement de GraphHopper %GH_VERSION%...
  curl -fL --retry 5 -o data\graphhopper-web-%GH_VERSION%.jar https://repo1.maven.org/maven2/com/graphhopper/graphhopper-web/%GH_VERSION%/graphhopper-web-%GH_VERSION%.jar
)
if not exist data\ile-de-france-latest.osm.pbf (
  echo Telechargement de la carte Ile-de-France, environ 300 Mo...
  curl -fL --retry 5 -o data\ile-de-france-latest.osm.pbf https://download.geofabrik.de/europe/france/ile-de-france-latest.osm.pbf
)
echo Demarrage du serveur sur le port 8989...
java -Xmx6g -jar data\graphhopper-web-%GH_VERSION%.jar server config.yml
