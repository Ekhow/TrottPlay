# Vitesse et batterie de la trottinette en Bluetooth

TrottPlay peut lire la vitesse et la batterie directement depuis la trottinette,
au lieu de la vitesse GPS. C'est **expérimental** et **désactivé par défaut**
(Réglages > Trottinette).

## Comment ça marche, en deux mots

L'appli iSinwheel est une version renommée de **Smart Life**, l'appli de la marque
chinoise **Tuya**. La trottinette parle donc le « langage » Bluetooth de Tuya :

- les messages sont **chiffrés** avec une clé propre à ta trottinette, la **localKey** ;
- pour se présenter, il faut aussi son **uuid** et son **deviceId** ;
- les infos arrivent sous forme de « points de données » (DP) : un numéro et une valeur.
  Par exemple « DP 3 = 235 » peut vouloir dire 23,5 km/h.

Ces 3 identifiants sont dans ton compte Tuya, pas dans la trottinette. Le problème :
un compte iSinwheel ne peut pas être relié aux outils de Tuya. Il faut donc ajouter
la trottinette dans l'appli **Smart Life** (même fabricant, même fonctionnement).

**Lecture seule.** TrottPlay se présente, demande l'état et accuse réception des
messages. Il n'envoie jamais de commande qui change un réglage (vitesse max,
phares, verrouillage...). Ça ne peut pas abîmer la trottinette.

## Ce dont tu as besoin

- La trottinette allumée, à côté de toi.
- Ton téléphone Android et ton PC Windows.
- 30 minutes environ, à faire une seule fois.

## Étape 1 : passer la trottinette sur Smart Life

1. Dans l'appli **iSinwheel**, ouvre ta trottinette, puis les réglages (⚙ ou « ... »)
   et choisis **Supprimer l'appareil**.
2. Installe **Smart Life** depuis le Play Store et crée un compte (pays : France).
3. Allume la trottinette, active le Bluetooth du téléphone, puis dans Smart Life
   appuie sur **+** > **Ajouter un appareil**. La trottinette doit apparaître
   toute seule. Valide.
4. Vérifie que Smart Life affiche bien la batterie et la vitesse.

Si Smart Life ne trouve pas la trottinette : remets-la dans iSinwheel et dis-le-moi,
on cherchera une autre méthode.

## Étape 2 : relier Smart Life au site de Tuya (sur le PC)

1. Va sur [platform.tuya.com](https://platform.tuya.com) et crée un compte gratuit.
2. Menu **Cloud** > **Development** > **Create Cloud Project**.
   - Nom : `TrottPlay` ; Industry : *Smart Home* ; Development Method : *Smart Home* ;
     Data Center : **Central Europe**.
   - À l'écran des services, garde **IoT Core** (essai gratuit) et valide.
3. Dans le projet, onglet **Devices** > **Link App Account** > **Add App Account**.
   Un QR code s'affiche.
4. Sur le téléphone, dans Smart Life : onglet **Moi** > icône de scan en haut à droite,
   et scanne le QR code. Confirme.
5. La trottinette apparaît dans la liste du site. Copie son **Device ID**.

## Étape 3 : récupérer la localKey et l'uuid

1. Menu **Cloud** > **API Explorer**.
2. Dans la liste à gauche : **Device Management** > **Query Device Details**
   (ou « Get Device Information »).
3. Colle le Device ID et clique **Submit Request**.
4. Dans la réponse, note :
   - `local_key` : 16 caractères, c'est la **localKey** ;
   - `uuid` ;
   - `id` : c'est le **deviceId**.

**Ne colle jamais ces valeurs dans le chat** : elles donnent accès à ta trottinette.
Tape-les directement dans TrottPlay.

### Bonus : les numéros de vitesse et de batterie

Toujours dans l'API Explorer, cherche **Query Properties** (« Device Control » ou
« Device Shadow »). La réponse liste les DP avec leur numéro (`dp_id`) et leur nom
(`code`), par exemple `battery_percentage` ou `speed`. Note les numéros.
Sinon, pas grave : l'étape 4 permet de les trouver en roulant.

## Étape 4 : dans TrottPlay

1. **Ferme Smart Life** (la trottinette n'accepte qu'une appli connectée à la fois).
2. TrottPlay > **Réglages** > **Trottinette (expérimental)**.
3. Colle `localKey`, `uuid` et `deviceId`. Laisse « Adresse Bluetooth » vide.
4. Appuie sur **Enregistrer**, puis active **Lire vitesse et batterie en Bluetooth**
   et accepte la demande d'autorisation Bluetooth.
5. L'état passe par « Recherche » → « Connexion » → « Identification » → **Connectée**.
6. La liste **Valeurs reçues** montre tout ce que la trottinette envoie. Roule un peu :
   - la valeur qui suit ta vitesse est le DP de la **vitesse**. Si elle affiche 235 à
     23,5 km/h, mets l'échelle à `0.1` ;
   - la valeur entre 0 et 100 qui ne bouge presque pas est la **batterie**.
7. Tape ces deux numéros, **Enregistrer**. La vitesse affichée vient alors de la trottinette.

## Si ça coince

Appuie sur **Journal** dans la même section et envoie-moi une capture d'écran
(elle ne contient pas la localKey).

- **« Message illisible : CRC invalide »** : la localKey est fausse, ou la trottinette
  a été réinstallée dans une appli depuis (ça change la clé). Refais l'étape 3.
- **« Identification refusée »** : uuid ou deviceId faux.
- **« Trottinette introuvable »** : elle est éteinte, trop loin, ou une autre appli
  y est déjà connectée.
- **« Ce n'est pas un appareil Tuya »** : la recherche a trouvé un autre appareil.
  Efface l'adresse Bluetooth et réessaie à côté de la trottinette.

## Les fichiers du code

- `TuyaBleProtocol.kt` : fabrique et décode les messages (chiffrement, découpage
  en morceaux de 20 octets, lecture des DP). Vérifié contre l'implémentation open
  source [ha_tuya_ble](https://github.com/PlusPlus-ua/ha_tuya_ble) (Home Assistant).
- `ScooterLink.kt` : la connexion Bluetooth (recherche, connexion, échanges, journal).
- `ScooterSettings.kt` : la section des Réglages et la mémorisation des identifiants
  (stockés seulement sur le téléphone).
