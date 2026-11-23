# Contexte du projet (reprise en local)

Je suis Thomas. Réponds-moi toujours en français. On reprend un projet commencé dans une session Claude Code dans le cloud. On le continue maintenant **en local sur mon PC**, avec mon téléphone branché en **débogage USB** (je le préfère au sans-fil), pour tester la vraie appli directement sans réinstaller à la main.

## Le projet
- J'ai un **Nothing Phone (4a) Pro**, avec une matrice Glyph de **13×13**. Les jouets ne tournent que **sur l'écran de veille (AOD)**, écran éteint.
- C'est une version perso simplifiée de **GlyphWorks** : une appli Android en Kotlin/Compose, upstream `linuxct/glyphworks`. **Ne jamais rien pousser sur l'upstream.**
- Dépôt : `github.com/thomasfzs/glyphworks-perso`, branche **`main`** (on a abandonné `regles-simples`, qui était au même point). Dernier commit de code : `a451c15`.
- **Règles Git** :
  - commit en local à chaque nouvelle version ;
  - push seulement quand j'ai testé et dit que c'est bon ;
  - avant chaque push, relire le diff comme si le dépôt était public (pas de secrets, données perso ou fichiers de debug).
- Méthode de travail choisie :
  1. On fait une maquette.
  2. Je valide.
  3. Tu codes pour que l'appli soit exactement comme la maquette.
  4. Je teste sur le téléphone et je fais mes retours.
- La maquette v6, validée, est dans `mockups/glyphworks-app.html`.

## Ce que fait l'appli (design validé)
- **3 onglets en bas** : Jouets, Dessins, Règles.
- **Engrenage** en haut : il ouvre Paramètres (configuration, réglages, tutoriels).
- **Supprimés** : la bibliothèque de pipelines, l'éditeur de blocs, « créer un jouet », les contrôles perso, les fonctions avancées, le tutoriel Pipeline et le jouet **Ambiant** (il plantait l'appli en veille).

### Jouets
- **Une case = un jouet actif.** On peut tout décocher. Décocher un jouet coupe ses règles. Activer une règle coche son jouet.
- Les jouets actifs sont affichés en premier.
- Une carte « **Matrice éteinte** » (id `blank`) est la base noire : la matrice reste noire et ne s'allume qu'avec les règles.
- Par défaut, seule l'Horloge est cochée.

### Règles simples
- Forme : **Quand → Afficher → Pendant**. Elles marchent avec tous les jouets, y compris leur action (lancer le dé, etc.), et avec mes dessins.
- Elles proposent des heures de nuit réglables. Pour « deux tapes au dos », il y a l'option « seulement retourné ».
- La règle « Musique » ne se déclenche qu'avec une appli de musique.
- **L'ordre de la liste fait la priorité** : la règle du haut passe devant. Les flèches ↑↓ changent l'ordre.
- Règles par défaut : deux tapes → météo 10 s ; 8 h → météo 30 s ; en charge → batterie (désactivée) ; retourné → horloge.
- Les réglages de chaque jouet montrent ses règles, avec un raccourci « ajouter une règle ».

### Dessins
- Import depuis un fichier, une photo, un GIF, une vidéo ou du texte collé, ou avec une consigne toute prête pour une IA.
- Pour les photos : pas d'animation par défaut, aperçu en direct pendant le zoom et le cadrage, cercle de recadrage, mode « Contours ».

### Divers
- Visualiseur : style « depuis le centre ».
- Appli traduite en français.

## Code, fichiers clés
- `pipeline-core/.../Catalog.kt` : entrées `music.app` et événement `tap.double`.
- `app/.../pipeline/simple/SimpleRule.kt` : le modèle, les règles par défaut et `SimpleRuleCompiler`, qui transforme une règle en PipelineDocument. Priorité = `priorityAt(index, count)`.
- `app/.../pipeline/simple/SimpleRuleRepository.kt` : enregistrement, ordre, `disableForToy`, `applyAll`.
- `PipelineController.kt` : exécute les règles et définit le document `blank`.
- `PipelineInputs.kt` : contient `TapDetector.kt` (détecteur deux tapes) et `MusicApps.kt` (détection musique, qui demande l'accès aux notifications).
- `ui/MainActivity.kt` : onglets, Paramètres, `installSimpleRuleDefaults()`.
- `ui/ToysTab.kt` et `ui/ToyDeck.kt` : jouets, avec `HIDDEN_TOYS = {"ambient"}`.
- `ui/pipeline/simple/SimpleRulesTab.kt`, `SimpleRulesActivity.kt` (éditeur) et `SimpleRuleWording.kt`.
- `ui/design/MediaConverter.kt`, `MediaToDesignActivity.kt` et `ui/DesignImportSheet.kt`.
- Textes : `res/values(-fr)/strings_simple_rules.xml` et `strings_designs_import.xml`. En anglais, échapper les apostrophes (`\'`).
- Tests :
  - `SimpleRuleCompilerTest` (8 tests) et `TapDetectorTest` (5 tests).
  - Commande : `gradlew :app:testDebugUnitTest --tests "*SimpleRuleCompilerTest*" --tests "*TapDetectorTest*"`

## Compilation
- Gradle 9.6, AGP 9.4.1, Kotlin 2.4.21, **JDK 17**, compileSdk 37 (plateforme `android-37.0`, build-tools 36.0.0), minSdk 33.
- `local.properties` doit contenir `sdk.dir=<chemin du SDK Android>`.
- Une seule variante (les variantes `github` et `play` de l'original ont été supprimées le 23/11/2026). Compilation : **`gradlew :app:assembleDebug`**.
  - Le fichier produit est `app/build/outputs/apk/debug/app-debug.apk`.
  - Identifiant de l’appli : `io.github.thomasfzs.glyphworks`, nom « GlyphWorks perso ». Les paquets Kotlin gardent `space.linuxct.glyphworks…` (namespace inchangé).
- La signature de debug utilise `keystore/perso-debug.keystore` (android / androiddebugkey / android), qui est commitée. Chaque nouvel APK s'installe donc par-dessus l'ancien sans perte de données.

## Sur le téléphone
- Play Protect bloque les APK installés à la main. Il faut aussi autoriser les « paramètres restreints » (Paramètres → Applis → GlyphWorks → ⋮) pour activer l'accès aux notifications et l'accessibilité.
- Le but en local : `adb install -r` en débogage sans fil, `adb logcat` pour lire les plantages, `adb exec-out screencap -p` pour voir l'écran.

## Où on en est
- J'ai installé la version précédente. Retours :
  - Le double tap marche bien.
  - « Retourné » buguait quand deux règles se chevauchaient.
  - Impossible de tester la musique à cause de l'accès aux notifications.
- La version suivante (commit `a451c15`) corrige ça. Elle est installée en USB depuis le PC, mais **je ne l'ai pas encore testée**.
- La chaîne de test locale est en place depuis le 23/11/2026.
  - L'ancienne clé de debug n'avait jamais été commitée : une nouvelle clé a été créée.
  - L'appli a été désinstallée puis réinstallée une fois.
  - Les versions suivantes s'installent avec `adb install -r`.
- Étapes suivies pour la mise en place :
  1. Vérifier ou installer JDK 17, le SDK Android (Android Studio ou cmdline-tools), adb et Git.
  2. Cloner le dépôt (branche `main`).
  3. Compiler `assembleDebug`.
  4. M'aider à associer le téléphone en débogage sans fil (Options pour les développeurs → Débogage sans fil → « Associer avec un code », puis `adb pair IP:PORT CODE` et `adb connect IP:PORT`).
  5. Installer l'APK avec `adb install -r`.
- Ensuite, on itère : je teste, je fais mes retours, tu corriges, tu réinstalles, et tu lis le logcat en cas de plantage.
