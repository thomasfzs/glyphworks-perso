#!/usr/bin/env bash
# Enregistre une session de test : journal complet du téléphone + réglages de l'appli
# au début et à la fin. Arrêt : Ctrl+C, ou après la durée donnée (secondes, défaut 1200).
#   tools/diagnostic/record.sh [dossier] [durée]
set -u
ADB="${ADB:-$HOME/Code/Android/Sdk/platform-tools/adb}"
PKG=io.github.thomasfzs.glyphworks
PREFS=/data/user_de/0/$PKG/shared_prefs/prefs.xml
OUT="${1:-diagnostic-$(date +%Y%m%d-%H%M%S)}"
DURATION="${2:-1200}"
mkdir -p "$OUT"
"$ADB" shell run-as $PKG cat $PREFS > "$OUT/prefs-debut.xml" 2>/dev/null
"$ADB" logcat -c
echo "Enregistrement dans $OUT (Ctrl+C pour arrêter)"
trap 'echo' INT
timeout "$DURATION" "$ADB" logcat -v threadtime > "$OUT/logcat.txt"
"$ADB" shell run-as $PKG cat $PREFS > "$OUT/prefs-fin.xml" 2>/dev/null
echo "Fini : $(wc -l < "$OUT/logcat.txt") lignes"
