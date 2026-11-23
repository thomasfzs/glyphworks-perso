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

Le code de départ est GlyphWorks **3.5.0** (commit amont `97a8d74`, 17 octobre 2026). Les changements de cette version ont été conçus à partir de maquettes, puis codés avec l'aide de Claude (Anthropic), comme l'appli d'origine, qui a été écrite avec Claude et Codex.

## Ce qui change par rapport à l'original

**Une interface en 3 onglets** : Jouets, Dessins, Règles. Le reste (configuration, réglages, tutoriels) passe derrière l'engrenage, dans Paramètres.

**Jouets**
- Une case = un jouet actif. On peut tout décocher.
- Un jouet « **Matrice éteinte** » laisse la matrice noire : elle ne s'allume qu'avec les règles.
- Par défaut, seule l'Horloge est active.

**Règles simples** (nouveau)
- Chaque règle s'écrit **Quand → Afficher → Pendant**. Par exemple : « deux tapes au dos → météo → 10 s ».
- Déclencheurs : une heure, la charge, téléphone retourné, deux tapes au dos (avec l'option « seulement retourné »), musique en cours (seulement depuis une appli de musique)…
- Une règle peut lancer n'importe quel jouet, y compris son action (lancer le dé, etc.), ou afficher un de tes dessins.
- Des heures de nuit sont réglables.
- **L'ordre de la liste fait la priorité** : la règle du haut passe devant. On la change avec les flèches ↑↓.
- Les réglages de chaque jouet montrent les règles qui l'utilisent.

**Dessins**
- Import depuis un fichier, une photo, un GIF, une vidéo ou du texte collé, ou avec une consigne toute prête pour une IA.
- Pour les photos : aperçu en direct pendant le cadrage, cercle de recadrage, mode « Contours ».

**Retiré** : l'assistant de dessin OpenAI, le vérificateur de mises à jour, la demande d'avis Play Store, la bibliothèque et l'éditeur de pipelines, « créer un jouet », les contrôles perso, les fonctions avancées, le tutoriel Pipeline et le jouet Ambiant (il faisait planter l'appli en veille).

**Divers** : appli traduite en français, visualiseur de musique en style « depuis le centre ».

La touche Essential, l'éditeur de pixels et les autres jouets viennent de l'appli d'origine. Le [README amont](https://github.com/linuxct/glyphworks#readme) et [`docs/TOYS.md`](docs/TOYS.md) les décrivent.

## État

- Projet perso, en cours. Il n'y a **pas de version publiée** : pas d'APK, pas de Play Store.
- Testé uniquement sur un Nothing Phone (4a) Pro. Le Phone (3) n'est pas testé.
- Les maquettes de l'interface sont dans [`mockups/`](mockups/).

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
