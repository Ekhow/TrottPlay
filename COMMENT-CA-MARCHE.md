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

### Le serveur en ligne : `server/deploy/`

| Fichier | À quoi il sert |
| --- | --- |
| `trottplay.service` | Fait tourner le serveur de routage en permanence sur le VPS (redémarre tout seul). |
| `nginx-https.conf` | Fichier nginx à part, rien que pour TrottPlay : HTTPS, refuse toute requête sans la clé TrottPlay, sauf la page pour les amis. |
| `installer.sh` | Lancé sur le VPS par GitHub : met la nouvelle carte et la page pour les amis en place, puis redémarre. |
| `desinstaller.sh` | Retire complètement TrottPlay du VPS, sans toucher aux autres sites. |
| `page-amis/` | La page web d'installation pour les amis (guide pas à pas + bouton « Installer TrottPlay »). |

Le VPS n'a que 4 Go de mémoire, donc c'est GitHub qui fait le gros calcul de la carte,
puis il l'envoie au VPS. L'adresse du serveur est du type `https://1-2-3-4.sslip.io`
(ton adresse IP avec des tirets) : sslip.io est un service gratuit qui donne un nom
à une adresse IP, ce qui permet d'avoir le HTTPS sans acheter de nom de domaine.

## L'app : `android/`

| Fichier | À quoi il sert |
| --- | --- |
| `app/src/main/java/fr/trottplay/app/MainActivity.kt` | Le tableau de bord : un dock en bas (heure, Plans, Musique, Appels, Réglages) et l'écran choisi au-dessus. Dans Plans : carte plein écran, recherche ou carte de manœuvre en haut, vitesse et mini-lecteur en bas. Au-dessus de 5 km/h, recherche, réglages et bouton « terminer » sont bloqués. En paysage : onglets à gauche, carte au centre, vitesse en haut à droite, musique en bas à droite. |
| `app/src/main/java/fr/trottplay/app/SearchPanel.kt` | La barre de recherche : champ « Départ » (ta position par défaut) et champ « Arrivée », avec des suggestions pendant que tu tapes. |
| `app/src/main/java/fr/trottplay/app/Geocoder.kt` | Transforme une adresse ou un nom de lieu en coordonnées GPS, grâce au service gratuit de l'IGN (Géoplateforme). |
| `app/src/main/java/fr/trottplay/app/TrottMap.kt` | La carte (bibliothèque MapLibre, fond OpenFreeMap) : ta position en point bleu et l'itinéraire en trait épais. |
| `app/src/main/java/fr/trottplay/app/Navigator.kt` | Le copilote : sait où tu es sur l'itinéraire, quelle est la prochaine manœuvre et à quelle distance, et détecte si tu sors du tracé (plus de 40 m) pour lancer un recalcul. |
| `app/src/main/java/fr/trottplay/app/VoiceGuide.kt` | La voix : annonce chaque virage vers 150 m puis juste avant, et l'arrivée. |
| `app/src/main/java/fr/trottplay/app/MusicController.kt` | Pilote la musique de n'importe quelle app (Spotify, Deezer...) : titre, pochette, lecture/pause, suivant, précédent, plus les boutons propres à l'app (J'aime, aléatoire...). Récupère aussi l'icône et la couleur de l'app. |
| `app/src/main/java/fr/trottplay/app/MusicUi.kt` | La musique à l'écran : mini-lecteur flottant sur la carte et écran Musique plein format. |
| `app/src/main/java/fr/trottplay/app/Ui.kt` | Les couleurs et arrondis de l'interface, réunis pour pouvoir les changer facilement. |
| `app/src/main/java/fr/trottplay/app/MediaListenerService.kt` | Service « badge » obligatoire pour qu'Android autorise TrottPlay à piloter la musique (accès aux notifications). |
| `app/src/main/java/fr/trottplay/app/RoutingClient.kt` | Le « messager » qui envoie la demande au serveur et lit la réponse (tracé, distance, durée, part sur piste cyclable). |
| `app/src/main/res/drawable/ic_launcher_*.xml` | Le logo : dégradé bleu vers turquoise avec une trottinette blanche au centre. |
| `app/src/main/AndroidManifest.xml` | La carte d'identité de l'app : son nom et les permissions demandées (Internet, GPS). |
| `app/build.gradle.kts`, `build.gradle.kts`, `settings.gradle.kts` | Les recettes de fabrication de l'app et la liste des bibliothèques utilisées. |
| `gradlew`, `gradle/` | L'outil qui fabrique l'APK. Tu n'as pas à y toucher. |

## Les vérifications automatiques : `.github/workflows/`

À chaque modification, GitHub fait tourner deux contrôles tout seul :

- **APK Android** : fabrique l'app et met le fichier `TrottPlay-apk` en téléchargement
  (onglet *Actions* du dépôt, puis le dernier passage, en bas de page).
- **Itinéraires sûrs** : télécharge la vraie carte d'Île-de-France et vérifie les trajets
  Andrésy, Conflans et Maurecourt.
- **Déployer le serveur** : à chaque changement du serveur sur la branche principale, et
  chaque lundi à 4 h pour avoir une carte à jour, calcule la carte et l'installe sur le VPS.
  Il utilise trois secrets du dépôt (`VPS_HOST`, `VPS_USER`, `VPS_SSH_KEY`) que toi seul
  as saisis. La clé d'accès de l'app est fabriquée à partir de ces secrets, elle n'est
  jamais écrite dans le code.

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

## Version 0.5 : style « Grille verte », mise à jour intégrée

- `Ui.kt` : la nouvelle palette (fond noir, néon vert `#30FF9A`, touches cyan et rose), plus deux
  outils de dessin : `neonCard()` (carte noire avec liseré lumineux) et `neonGrid()` (la grille verte
  en perspective au fond de l'écran, comme sur le logo).
- `TrottMap.kt` : `neonTheme()` repeint la carte OpenFreeMap en sombre (fond noir, routes vert éteint,
  noms de rues vert clair). Le trajet est tracé en vert avec un halo flou.
- Logo : `ic_launcher_background.xml` (fond noir + grille) et `ic_launcher_foreground.xml`
  (trottinette néon ; le halo est imité par plusieurs traits de plus en plus larges et transparents).
- Bouton ⟳ dans le dock / la barre latérale : bascule portrait ↔ paysage et s'en souvient.
- Bandeau de trajet compact : flèche, distance et rue sur une seule ligne, temps restant à droite.
- `Updater.kt` + Réglages > Mise à jour : l'app lit `https://<serveur>/app/version.json`, télécharge
  `trottplay.apk` (avec la clé TrottPlay) et ouvre l'installeur d'Android. Le workflow « APK Android »
  dépose chaque nouvel APK sur le VPS (`/opt/trottplay/app/`), servi par Caddy. Le numéro de version
  augmente tout seul à chaque fabrication (`100 + numéro du build GitHub`).

## Version 0.6 : trott garée, bilan du trajet, alerte pluie

- `Extras.kt` regroupe les trois fonctions :
  - `Parking` : la position de la trott est notée à la fin de chaque trajet (ou avec « Garer ma trott ici »).
    Elle s'affiche sur la carte (rond cyan « P ») et dans une pastille avec la distance.
  - `TripStats` : additionne la distance réellement parcourue (GPS), le temps, la vitesse moyenne et
    maximale. Un bilan s'affiche à l'arrivée ; le total de tous les trajets est dans Réglages.
  - `Weather` : prévisions de pluie minute par minute d'Open-Meteo (gratuit, sans compte). Seule une
    position arrondie à ~1 km est envoyée. Vérifié au départ puis toutes les 10 minutes en roulant,
    avec une annonce vocale si la pluie arrive.

## Page d'installation pour les amis

Une page web, hébergée sur le VPS, pour que tes amis installent TrottPlay tout seuls :
un gros bouton « Installer TrottPlay » (télécharge toujours la dernière version) et un
guide pas à pas (sources inconnues, Play Protect, autorisations, mises à jour).

- Son adresse est **secrète** (du type `https://…sslip.io/amis-xxxxxxxxxxxx/`) : seuls ceux
  qui ont le lien la trouvent. Elle s'affiche à la fin du workflow « Déployer le serveur »,
  dans le résumé (section « Lien à envoyer à tes amis »).
- La page ne donne accès qu'à elle-même, à l'APK et à son numéro de version. Tout le reste
  du serveur demande toujours la clé TrottPlay.
- Sur iPhone, elle explique que l'app n'existe pas encore ; sur ordinateur, elle propose de
  copier le lien pour l'ouvrir sur le téléphone.
