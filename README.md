# Pixel Clock Widget Pack (Android)

![Aperçu Pixel Clock Widget](docs/preview.png)

Pack de **5 widgets Android natifs** au style Material You sombre, avec rendu haute résolution en police **Outfit SemiBold tabulaire**, icônes **Material Symbols Rounded** et hub unifié de personnalisation.

> Projet indépendant, non affilié à Google LLC.  
> **Usage strictement non commercial** : toute utilisation dans un projet ou service payant/commercial est interdite (voir [LICENSE](LICENSE)).

## Les 5 widgets du pack

1. **Horloge & At a Glance**
   - Disposition **Horizontale** (`13:11:58`) ou **Empilée** (style écran de verrouillage).
   - Secondes **Masquées**, **Normales** ou **Discrètes**, pulsation douce des `:`, carillon à l'heure pile (mode nuit `22h–8h`).
   - Ligne *At a Glance* modulaire : Date, Météo, Batterie Bluetooth, Prochaine alarme, Prochaine prière.
2. **Météo 5 jours**
   - Température actuelle, min/max du jour, risque de pluie et prévisions 5 jours via **Open-Meteo** (sans clé API, ville ou position).
3. **Batterie & Appareils**
   - Niveau de batterie du téléphone (`Téléphone · modèle` / `En charge` ou `Chargé à X%`) et des appareils Bluetooth connectés empilés pleine largeur, avec prise en charge du détail **Gauche / Droite / Boîtier** (Google Fast Pair BLE, HFP et métadonnées Android).
4. **Horaires de prière**
   - Les 5 prières du jour (Aladhan UOIF méthode 12) avec mise en avant de la prochaine prière et compte à rebours en direct.
5. **Compteur / Objectif interactif**
   - Boutons `−` et `+` directement utilisables sur l'écran d'accueil, nom/objectif/pas personnalisables et barre de progression.

## Thème & optimisation batterie
- Palettes **Lavande** (`#141218` / `#D0BCFF`), **Lavande +**, **Pixel Bleu**, **Sauge**, **Terracotta**, **Material You** dynamique (Android 12+) et **couleur hex personnalisée**.
- Slider d'**opacité du fond** (`0 %` à `100 %`) appliqué uniformément sur tous les widgets du pack, avec largeur par défaut **5 colonnes** pour un centrage natif sur les grilles Pixel.
- Rendu Canvas haute résolution en police tabulaire dérivée d'Outfit SemiBold (contourne le blocage `@font/` des `RemoteViews` sur Android 14–16).
- **Optimisé pour la batterie** : arrêt complet du rafraîchissement écran éteint, passage automatique en mode éco `HH:mm` lorsque l'Économiseur de batterie Android est actif, cache de rendu et mises à jour différentielles.

## Installation

Télécharge directement l'APK depuis l'onglet [**Releases**](https://github.com/blancehydro/Pixel-Clock-Widget/releases), ou compile depuis les sources :

```powershell
.\gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

Prérequis de compilation : JDK 17+ et Android SDK (API 36).

## Licences

- **Code source** : [PolyForm Noncommercial License 1.0.0](LICENSE) — libre pour un usage personnel, éducatif ou non commercial ; **tout usage commercial ou payant est strictement interdit**.
- **Police Outfit et variante tabulaire (`outfit_clock.ttf`)** : [SIL Open Font License 1.1](LICENSES/OFL-Outfit.txt) (`The Outfit Project Authors`).
- **Icônes Material Symbols Rounded & bibliothèques AndroidX / Material** : licence Apache 2.0.
