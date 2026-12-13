<p align="center" width="100%">
  <img src="art/ic_launcher_512.png" alt="Logo GlyphWorks" width="160"><br/>
</p>

# GlyphWorks — version perso simplifiée

Il s'agit d'une **version personnelle et simplifiée** de [GlyphWorks](https://github.com/linuxct/glyphworks), l'appli de [linuxct](https://github.com/linuxct) qui fait tourner des jouets Glyph sur la matrice des téléphones Nothing.

> **Ce n'est pas le projet officiel.** Tout le mérite de l'appli d'origine revient à linuxct. Pour la version complète, ses mises à jour, ses téléchargements ou la fiche Google Play, va sur **[linuxct/glyphworks](https://github.com/linuxct/glyphworks)**. Ne signale pas là-bas les problèmes de cette version.

![Licence : AGPL v3](https://img.shields.io/badge/licence-AGPL--3.0-black.svg)
![Téléphone testé](https://img.shields.io/badge/test%C3%A9%20sur-Nothing%20Phone%20(4a)%20Pro-black)

---

## Pourquoi cette version

Je l'utilise sur mon **Nothing Phone (4a) Pro**, dont la matrice Glyph fait 13×13 et n'affiche les jouets que sur l'écran de veille (écran éteint). L'appli d'origine fait beaucoup de choses ; je voulais quelque chose de plus simple à régler au quotidien.

Le code de départ est GlyphWorks **3.5.0** (commit amont `97a8d74`, 17 octobre 2026). Les changements de cette version ont été conçus à partir de maquettes puis testés sur le téléphone, et codés avec l'aide de Claude (Anthropic), comme l'appli d'origine, qui a été écrite avec Claude et Codex.

## Captures

<p align="center">
  <img src="docs/screenshots/regles.png" alt="Liste des règles" width="280">
  <img src="docs/screenshots/editeur.png" alt="Éditeur d’une règle" width="280">
</p>

## Ce qui change par rapport à l'original

**Deux onglets : Règles et Dessins.** Il n'y a plus de jouet affiché en permanence : la matrice reste éteinte et ne s'allume que quand une règle se déclenche. Les réglages passent derrière l'engrenage.

**Règles**
- Chaque règle se lit comme une phrase : **Quand → Afficher → Pendant**. Par exemple : « téléphone retourné → horloge, tant que c'est vrai » ou « deux tapes au dos → yeux → 10 s ».
- Déclencheurs, regroupés :
  - **Téléphone** : retourné, secoué, deux tapes au dos ;
  - **En fond** : toujours, musique en cours, en charge ;
  - **Notifications** d'une appli choisie ;
  - **Heure** fixe.
- **« Seulement si »** : une règle peut attendre en plus que le téléphone soit retourné, en charge ou qu'une musique joue. Exemple : secoué *et* en charge.
- Les règles d'état s'arrêtent tout de suite quand l'état cesse (on relève le téléphone, la matrice s'éteint).
- Une règle peut afficher n'importe quel jouet, y compris son action (lancer le dé, la pièce…), ou un de tes dessins.
- **Animation d'entrée** au choix avant le jouet : anneau, fondu, balayage, scintillement, ou aucune.
- **L'ordre de la liste fait la priorité** : la règle du haut passe devant. On réordonne par appui long puis glisser.
- Heures de nuit réglables.
- Les animations du système Nothing (charge, etc.) passent avant les règles.

**Dessins**
- Import depuis un fichier, une photo, un GIF, une vidéo ou du texte collé, ou avec une consigne toute prête pour une IA.
- Pour les photos : aperçu en direct pendant le cadrage, cercle de recadrage, mode « Contours ».

**Retiré** : l'onglet Jouets, l'assistant de dessin OpenAI, le vérificateur de mises à jour, la demande d'avis Play Store, la bibliothèque et l'éditeur de pipelines, « créer un jouet », les contrôles perso, les fonctions avancées, le style Nothing OS 5, le tutoriel Pipeline et le jouet Ambiant (il faisait planter l'appli en veille).

**Divers** : appli traduite en français, visualiseur de musique en style « depuis le centre ».

Les jouets eux-mêmes (horloge, yeux, dé, météo…), la touche Essential et l'éditeur de pixels viennent de l'appli d'origine. Le [README amont](https://github.com/linuxct/glyphworks#readme) et [`docs/TOYS.md`](docs/TOYS.md) les décrivent.

## État

- Projet perso, en cours. Il n'y a **pas de version publiée** : pas d'APK, pas de Play Store.
- Testé uniquement sur un Nothing Phone (4a) Pro. Le Phone (3) n'est pas testé.
- Les maquettes des premières versions de l'interface sont dans [`mockups/`](mockups/).

## Compiler

JDK 17, SDK Android avec la plateforme `android-37.0` et les build-tools 36.0.0. Indique le chemin du SDK dans `local.properties` (`sdk.dir=...`).

```sh
./gradlew :app:assembleDebug            # APK de debug
adb install -r app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest        # tests
adb logcat -s GlyphWorks                # journaux de l'appli
```

L'appli s'appelle « GlyphWorks perso » et a son propre identifiant Android (`io.github.thomasfzs.glyphworks`) : elle peut être installée à côté de l'appli officielle. Le code Kotlin garde les noms de paquets d'origine (`space.linuxct.glyphworks…`).

Il n'y a qu'une seule variante. L'assistant de dessin OpenAI, le vérificateur de mises à jour et la demande d'avis Play Store de l'original ont été retirés. [`docs/TECHNICAL.md`](docs/TECHNICAL.md) (en anglais, venant de l'amont) décrit l'organisation du code, mais il parle encore des variantes `github` et `play`.

## Vie privée

C'est la même chose que dans l'original. La météo est optionnelle. Quand elle est activée, elle envoie une position approximative à [Open-Meteo](https://open-meteo.com/). Le comptage des notifications reste sur le téléphone et ne lit jamais leur texte. La règle « Musique » demande l'accès aux notifications pour savoir quelle appli joue. Il n'y a ni pub, ni statistiques, ni envoi de rapports de plantage. Détails : [`docs/privacy.md`](docs/privacy.md), rédigé pour l'appli d'origine.

## Licence

[AGPL-3.0](LICENSE), comme l'original. Code d'origine © linuxct et les contributeurs de GlyphWorks ; modifications de cette version © Thomas Fizames.

Geist est © The Geist Project Authors, sous [SIL Open Font License 1.1](app/src/main/assets/licenses/geist-ofl.txt).
