# Pixel Clock Widget (Android)

![Aperçu Pixel Clock Widget](docs/preview.png)

Widget d'horloge Android natif au style Material You sombre, avec rendu haute résolution en police **Outfit SemiBold tabulaire**, ligne *At a Glance* modulaire et personnalisation complète.

> Projet indépendant, non affilié à Google LLC.  
> **Usage strictement non commercial** : toute utilisation dans un projet ou service payant/commercial est interdite (voir [LICENSE](LICENSE)).

## Fonctionnalités

- **Typographie fidèle sur Android 8 à 16** : rendu Canvas haute résolution avec police tabulaire dérivée d'Outfit SemiBold (glyphes `tnum` à largeur fixe et empattements plats sur le `1`, deux-points optiquement centrés et atténués) — contourne le blocage des polices `@font/` dans `RemoteViews` sur Android 14–16.
- **Styles & dispositions** :
  - **Horizontale** (`13:11:58`) ou **Empilée** (style écran de verrouillage).
  - **Secondes** : masquées (`HH:mm`), normales (`HH:mm:ss`) ou discrètes (`HH:mm` grand + secondes compactes).
  - **Pulsation douce des deux-points `:`** en option.
  - **Palettes** : Lavande (`#141218` / `#D0BCFF`), Lavande +, Pixel Bleu, Sauge, Terracotta, **Material You** dynamique (Android 12+) et **couleur hex personnalisée**.
  - **Sliders fins** : opacité du fond (`0 %` à `100 %`) et taille du texte (`70 %` à `100 %`).
- **Ligne *At a Glance* modulaire** :
  - Date locale formatée
  - Météo **Open-Meteo** (sans clé API, 9 icônes vectorielles Material Symbols Rounded, choix par ville ou position)
  - Batterie Bluetooth (casque / écouteurs connectés)
  - Prochaine alarme système
  - Prochain horaire de prière (Aladhan UOIF méthode 12)
- **Son & interactions** :
  - Carillon horaire à l'heure pile (respecte le mode silencieux + plage nuit `22h–8h` + bouton test).
  - Zones tactiles séparées : clic sur l'heure → Horloge (ou réglages), clic sur la ligne du bas → rafraîchit et ouvre la météo.
  - Mise à jour en pause totale dès que l'écran est éteint (`ACTION_SCREEN_OFF`).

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
