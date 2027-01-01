#!/bin/bash
# Test sur émulateur : création, import, lecture, verrouillage, réouverture. Les captures sont noires : c'est voulu.
P=io.github.isaacbentura.coffretaseur; N=0; mkdir -p tests/out
ok(){ echo "::notice title=ok::$1"; }
diag(){ echo "--- écran"; ui | grep -o 'text="[^"]\+"' | head -40 | tr '\n' ' '; echo; adb logcat -b events -d | grep -E 'am_(anr|kill|proc_died|crash|finish)|wm_(finish|destroy)' | grep -E "$P|anr" | tail; adb logcat -b crash -d | tail -40; adb logcat -d | grep -E 'ANR in|Reason:|cr_|chromium:|Input dispatching' | grep -v nativeloader | tail -15; adb shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'; }
ko(){ diag; echo "::error title=RATE::$1"; exit 1; }
ui(){ adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml; }
wait_ui(){ for i in $(seq 1 15); do ui | grep -q "$1" && return 0; sleep 2; done; return 1; }
at(){ grep -o "text=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -o '\[[0-9,]*\]\[[0-9,]*\]' | tr '[],' '   '; }
tap(){ local b; b=$(ui | at "$1"); [ -z "$b" ] && ko "bouton introuvable : $1"; set -- $b; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); sleep 1; }
code(){ local u d b; u=$(ui); for d in $(echo "$1" | grep -o .); do b=$(echo "$u" | at "$d"); set -- $b; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); done; sleep 1; tap Confirm; }

python3 - <<'PY'
objs=[b"<</Type/Catalog/Pages 2 0 R>>",b"<</Type/Pages/Kids[3 0 R]/Count 1>>",b"<</Type/Page/Parent 2 0 R/MediaBox[0 0 300 400]/Contents 4 0 R/Resources<</Font<</F 5 0 R>>>>>>",b"<</Length 50>>stream\nBT /F 20 Tf 30 350 Td (FICHE SECRETE 4711) Tj ET  \nendstream",b"<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>"]
o=b"%PDF-1.4\n";x=[]
for i,b in enumerate(objs): x.append(len(o));o+=b"%d 0 obj"%(i+1)+b+b"endobj\n"
s=len(o);o+=b"xref\n0 6\n0000000000 65535 f \n"+b"".join(b"%010d 00000 n \n"%v for v in x)+b"trailer<</Size 6/Root 1 0 R>>\nstartxref\n%d\n%%%%EOF"%s
open("payslip.pdf","wb").write(o)
PY
# L'émulateur est lent : on attend qu'il soit calme et on masque les messages « ne répond pas » des autres applications.
adb shell settings put global hide_error_dialogs 1; adb shell am force-stop com.google.android.apps.nexuslauncher; sleep 20
adb install -r apk/app-debug.apk || exit 1
adb push payslip.pdf /sdcard/Download/payslip.pdf; adb shell content call --uri content://media --method scan_volume --arg external_primary >/dev/null; sleep 3
adb logcat -c
for i in 1 2 3; do adb shell am start -W -n $P/.MainActivity; sleep 8; adb shell dumpsys window | grep mCurrentFocus | grep -q $P && break; adb shell input keyevent 4; done
wait_ui "Create my vault" && ok "bienvenue affichée" || { ko "bienvenue non affichée"; }
tap "Create my vault"; code 482915; code 482915
wait_ui "Your recovery key" && ok "clé de secours affichée" || ko "pas de clé de secours"
KEYS=($(ui | grep -o 'text="[0-9A-Z]\{4\}"' | cut -d'"' -f2)); echo "groupes lus : ${#KEYS[@]}"
tap "I.ve written it down"; sleep 1
G=$(ui | grep -o 'group [1-6]' | head -1 | grep -o '[1-6]'); adb shell input text "${KEYS[$((G-1))]}"; sleep 1; adb shell input keyevent 111; sleep 1; tap Continue
wait_ui "Your vault is ready" && ok "coffre créé" || ko "coffre non créé"
tap "Add a document"; wait_ui "payslip.pdf" && ok "sélecteur de fichiers ouvert" || ko "fichier absent du sélecteur"
tap "payslip.pdf"; wait_ui "Store in the vault" && ok "document choisi" || ko "document non reçu"
tap "Store in the vault"; wait_ui "Delete the original?" && ok "document chiffré et vérifié" || ko "document non rangé"
tap "Delete the original"; sleep 3
adb shell ls /sdcard/Download | grep -q payslip && ko "original toujours là" || ok "original supprimé du téléphone"
tap "Payslips[^\"]*" ; tap "payslip [^\"]*"; wait_ui "More" || ko "document non ouvert"; sleep 3; ui | grep -q "No preview" && ko "PDF sans aperçu" || ok "PDF affiché"
adb logcat -d | grep -q "FATAL EXCEPTION" && ko "plantage" || ok "document ouvert sans plantage"
adb shell run-as $P ls -l files/coffre
adb shell "run-as $P grep -rl 'SECRETE\|payslip' files cache shared_prefs app_webview" | grep . && ko "texte lisible trouvé dans les fichiers de l'application" || ok "aucun texte lisible dans les fichiers"
adb exec-out screencap -p > tests/out/capture-noire.png
adb shell input keyevent 3; sleep 3; adb shell am start -W -n $P/.MainActivity
wait_ui "Enter your code" && ok "verrouillé en quittant" || ko "non verrouillé en quittant"
code 111222; wait_ui "Wrong code" && ok "mauvais code refusé" || ko "mauvais code non signalé"
code 482915; wait_ui "Payslips" && ok "réouvert avec le code" || ko "non réouvert"
CR=$(adb logcat -d | grep -E "FATAL EXCEPTION|chromium.*Uncaught" | head -3); [ -z "$CR" ] && ok "aucun plantage" || ko "$CR"
tap "Payslips[^\"]*"; tap "payslip [^\"]*"; wait_ui "More"; tap "Share"; sleep 1
B=$(ui | grep -o 'text="Share"[^>]*bounds="[^"]*"' | tail -1 | grep -o '\[[0-9,]*\]\[[0-9,]*\]' | tr '[],' '   '); set -- $B; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); sleep 5
adb shell dumpsys activity activities | grep -qi chooser && ok "fenêtre de partage ouverte" || ko "partage non ouvert"
exit $N
