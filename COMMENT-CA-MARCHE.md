# Comment marche TrottPlay

Ce fichier explique, sans jargon, à quoi sert chaque partie du projet.
Il sera mis à jour à chaque nouvelle étape.

## Vue d'ensemble

TrottPlay a deux morceaux qui se parlent :

1. **Le serveur de routage** (dossier `server/`). C'est le « cerveau » de la navigation :
   il connaît toutes les rues d'Île-de-France et calcule le trajet le plus sûr pour une
   trottinette. Il tourne sur un ordinateur (pour l'instant le tien).
2. **L'app Android** (dossier `android/`). C'est ce que tu vois sur le téléphone : la carte,
   ta position, ta vitesse. Quand tu choisis une destination, elle demande le trajet au serveur
   et le dessine.

```
Téléphone (app TrottPlay)  --- « de ici à là ? » --->  Serveur de routage
                           <--- tracé sûr ----------   (carte OpenStreetMap + profil trottinette)
```

## Le serveur : `server/`

| Fichier | À quoi il sert |
| --- | --- |
| `config.yml` | Les réglages du serveur : quelle carte charger, quelles infos garder sur chaque rue, sur quel port écouter (8989). |
| `profils/trottinette.json` | **Les règles de sécurité.** C'est ici qu'on dit : autoroutes et routes à plus de 50 km/h interdites, trottoirs et escaliers interdits, pistes cyclables favorisées, vitesse plafonnée à 25 km/h. Si un itinéraire te paraît mauvais, c'est ce fichier qu'on ajustera. |
| `lancer-serveur.sh` / `lancer-serveur.bat` | Démarrent le serveur (Mac/Linux ou Windows). Au premier lancement, ils téléchargent GraphHopper (le moteur de calcul) et la carte d'Île-de-France. |
| `tests/verifier_itineraires.py` | Le contrôleur : demande des trajets au serveur et vérifie tronçon par tronçon qu'aucune règle n'est violée. |
| `tests/trajets.json` | Les trajets de référence entre Andrésy, Conflans et Maurecourt. |
| `tests/carte-mini.osm` | Une mini-carte inventée (une route à 70 km/h, un trottoir, une piste cyclable, une rue à 30) pour vérifier que le profil choisit bien la piste. |
| `tests/tester.sh` | Démarre un serveur sur une carte donnée puis lance le contrôleur. |

D'où viennent les données ? D'**OpenStreetMap**, la carte libre et collaborative.
Quand une route n'indique pas sa limite de vitesse, le serveur applique la limite légale
française (50 km/h en ville, 80 km/h à la campagne), donc une petite route de campagne
est évitée par prudence.

## L'app : `android/`

| Fichier | À quoi il sert |
| --- | --- |
| `app/src/main/java/fr/trottplay/app/MainActivity.kt` | L'écran de conduite : recherche du trajet (ou résumé de l'itinéraire) en haut, carte au milieu, vitesse GPS en gros en bas, boutons « Nouveau trajet » et « Serveur ». |
| `app/src/main/java/fr/trottplay/app/SearchPanel.kt` | La barre de recherche : champ « Départ » (ta position par défaut) et champ « Arrivée », avec des suggestions pendant que tu tapes. |
| `app/src/main/java/fr/trottplay/app/Geocoder.kt` | Transforme une adresse ou un nom de lieu en coordonnées GPS, grâce au service gratuit de l'IGN (Géoplateforme). |
| `app/src/main/java/fr/trottplay/app/TrottMap.kt` | La carte (bibliothèque MapLibre, fond OpenFreeMap) : ta position en point bleu et l'itinéraire en trait épais. |
| `app/src/main/java/fr/trottplay/app/RoutingClient.kt` | Le « messager » qui envoie la demande au serveur et lit la réponse (tracé, distance, durée, part sur piste cyclable). |
| `app/src/main/AndroidManifest.xml` | La carte d'identité de l'app : son nom et les permissions demandées (Internet, GPS). |
| `app/build.gradle.kts`, `build.gradle.kts`, `settings.gradle.kts` | Les recettes de fabrication de l'app et la liste des bibliothèques utilisées. |
| `gradlew`, `gradle/` | L'outil qui fabrique l'APK. Tu n'as pas à y toucher. |

## Les vérifications automatiques : `.github/workflows/`

À chaque modification, GitHub fait tourner deux contrôles tout seul :

- **APK Android** : fabrique l'app et met le fichier `TrottPlay-apk` en téléchargement
  (onglet *Actions* du dépôt, puis le dernier passage, en bas de page).
- **Itinéraires sûrs** : télécharge la vraie carte d'Île-de-France et vérifie les trajets
  Andrésy, Conflans et Maurecourt.

## Essayer le prototype

1. **Installer Java** (version 17 ou plus) sur ton ordinateur, si ce n'est pas déjà fait.
2. **Lancer le serveur** : double-clic sur `server/lancer-serveur.bat` (Windows) ou
   `./server/lancer-serveur.sh` (Mac/Linux). Le premier lancement prend 5 à 15 minutes.
3. **Trouver l'adresse de ton ordinateur** sur le Wi-Fi (par exemple `192.168.1.23`).
4. **Installer l'APK** sur ton téléphone (téléchargé depuis l'onglet *Actions*), en
   autorisant l'installation depuis une source inconnue.
5. Dans l'app, bouton **Serveur** : saisir `http://192.168.1.23:8989` (ton adresse).
6. Tape ta destination dans **Arrivée** et choisis une suggestion (le départ est ta position, sauf si tu tapes une autre adresse). L'appui long sur la carte marche aussi pour choisir l'arrivée.

Limite actuelle : le téléphone doit être sur le même Wi-Fi que l'ordinateur. Pour rouler
avec, il faudra plus tard installer le serveur sur une petite machine en ligne.

## Ce qui viendra ensuite (MVP)

Guidage vocal tour par tour, bandeau « prochaine manœuvre », musique, appels,
verrouillage en roulant, mode économie de batterie.
