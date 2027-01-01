#!/bin/bash
# Test sur émulateur : création, import, lecture, verrouillage, réouverture. Les captures sont noires : c'est voulu.
P=io.github.isaacbentura.coffretaseur; N=0; mkdir -p tests/out
ok(){ echo "::notice title=ok::$1"; }
diag(){ echo "--- écran"; ui | grep -o 'text="[^"]\+"' | head -40 | tr '\n' ' '; echo; adb logcat -b events -d | grep -E 'am_(anr|kill|proc_died|crash|finish)|wm_(finish|destroy)' | grep -E "$P|anr" | tail; adb logcat -b crash -d | grep -A25 "Process: $P"; adb logcat -d | grep -E 'ANR in|Reason:|cr_|chromium:|Input dispatching' | grep -v nativeloader | tail -15; adb shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'; }
ko(){ diag; echo "::error title=RATE::$1"; exit 1; }
# Seulement notre application : l'outil de test plante parfois lui-même.
crashed(){ adb logcat -d | grep -A12 "Process: $P"; }
ui(){ adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml; }
wait_ui(){ for i in $(seq 1 15); do ui | grep -q "$1" && return 0; sleep 2; done; return 1; }
at(){ grep -o "text=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -o '\[[0-9,]*\]\[[0-9,]*\]' | tr '[],' '   '; }
tap(){ local b; b=$(ui | at "$1"); [ -z "$b" ] && ko "bouton introuvable : $1"; set -- $b; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); sleep 1; }
code(){ local u d b; u=$(ui); for d in $(echo "$1" | grep -o .); do b=$(echo "$u" | at "$d"); set -- $b; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); done; sleep 1; tap Confirm; }

python3 - <<'PY'
import datetime as D
def pdf(name,lines):
    t=b"BT /F 15 Tf 30 360 Td 24 TL "+b"".join(b"(%s) Tj T* "%l.encode() for l in lines)+b"ET"
    objs=[b"<</Type/Catalog/Pages 2 0 R>>",b"<</Type/Pages/Kids[3 0 R]/Count 1>>",b"<</Type/Page/Parent 2 0 R/MediaBox[0 0 400 400]/Contents 4 0 R/Resources<</Font<</F 5 0 R>>>>>>",b"<</Length %d>>stream\n"%len(t)+t+b"\nendstream",b"<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>"]
    o=b"%PDF-1.4\n";x=[]
    for i,b in enumerate(objs): x.append(len(o));o+=b"%d 0 obj"%(i+1)+b+b"endobj\n"
    s=len(o);o+=b"xref\n0 6\n0000000000 65535 f \n"+b"".join(b"%010d 00000 n \n"%v for v in x)+b"trailer<</Size 6/Root 1 0 R>>\nstartxref\n%d\n%%%%EOF"%s
    open(name,"wb").write(o)
pdf("payslip.pdf",["FICHE SECRETE 4711","BULLETIN DE PAIE","Periode du 01/11/2026 au 30/11/2026","Net a payer 2000,00"])
e=D.date.today()+D.timedelta(days=100); open("expire","w").write(e.isoformat())
pdf("card.pdf",["CARTE NATIONALE D'IDENTITE","Date de naissance","12/08/1990","Date d'expiration",e.strftime("%d/%m/%Y")])
PY
# L'émulateur est lent : on attend qu'il soit calme et on masque les messages « ne répond pas » des autres applications.
adb shell settings put global hide_error_dialogs 1; adb shell am force-stop com.google.android.apps.nexuslauncher; sleep 20
adb install -r apk/app-debug.apk || exit 1
adb push payslip.pdf card.pdf /sdcard/Download/; adb shell pm grant $P android.permission.CAMERA; adb shell pm grant $P android.permission.POST_NOTIFICATIONS; adb shell content call --uri content://media --method scan_volume --arg external_primary >/dev/null; sleep 3
adb logcat -c
for i in 1 2 3; do adb shell am start -W -n $P/.MainActivity; sleep 8; adb shell dumpsys window | grep mCurrentFocus | grep -q $P && break; adb shell input keyevent 4; done
wait_ui "Create my vault" && ok "bienvenue affichée" || { ko "bienvenue non affichée"; }
tap "Create my vault"; code 482915; code 482915
wait_ui "Your recovery key" && ok "clé de secours affichée" || ko "pas de clé de secours"
KEYS=($(ui | grep -o 'text="[0-9A-Z]\{4\}"' | cut -d'"' -f2)); echo "groupes lus : ${#KEYS[@]}"
tap "I.ve written it down"; sleep 1
G=$(ui | grep -o 'group [1-6]' | head -1 | grep -o '[1-6]'); adb shell input text "${KEYS[$((G-1))]}"; sleep 1; adb shell input keyevent 111; sleep 1; tap Continue
wait_ui "Your vault is ready" && ok "coffre créé" || ko "coffre non créé"
tap "Add a document"; tap "Choose a file"; wait_ui "payslip.pdf" && ok "sélecteur de fichiers ouvert" || ko "fichier absent du sélecteur"
tap "payslip.pdf"; wait_ui "Store in the vault" && ok "document choisi" || ko "document non reçu"
ui | grep -qE 'November 2026|2026-11' && ok "mois de paye lu dans le document" || ko "mois de paye non lu"
tap "Store in the vault"; wait_ui "Delete the original?" && ok "document chiffré et vérifié" || ko "document non rangé"
tap "Delete the original"; sleep 3
adb shell ls /sdcard/Download | grep -q payslip && ko "original toujours là" || ok "original supprimé du téléphone"
tap "Payslips[^\"]*" ; tap "payslip [^\"]*"; wait_ui "More" || ko "document non ouvert"; sleep 3; ui | grep -q "No preview" && ko "PDF sans aperçu" || ok "PDF affiché"
crashed && ko "plantage" || ok "document ouvert sans plantage"
adb shell run-as $P ls -l files/coffre
adb shell "run-as $P grep -rl 'SECRETE\|payslip' files cache shared_prefs app_webview" | grep . && ko "texte lisible trouvé dans les fichiers de l'application" || ok "aucun texte lisible dans les fichiers"
adb exec-out screencap -p > tests/out/capture-noire.png
adb shell input keyevent 3; sleep 3; adb shell am start -W -n $P/.MainActivity
wait_ui "Enter your code" && ok "verrouillé en quittant" || ko "non verrouillé en quittant"
code 111222; wait_ui "Wrong code" && ok "mauvais code refusé" || ko "mauvais code non signalé"
code 482915; wait_ui "Payslips" && ok "réouvert avec le code" || ko "non réouvert"
adb logcat -d | grep -E "chromium.*Uncaught" && ko "erreur dans la page"; crashed && ko "plantage" || ok "aucun plantage"
tap "Payslips[^\"]*"; tap "payslip [^\"]*"; wait_ui "More"; tap "Share"; sleep 1; tap "Share as it is"; sleep 5
adb shell dumpsys activity activities | grep -qi chooser && ok "fenêtre de partage ouverte" || ko "partage non ouvert"
# Étape 2 : date d'expiration, rappel, scan
adb shell am force-stop $P; adb shell am start -W -n $P/.MainActivity; wait_ui "Enter your code"; code 482915; wait_ui "Add a document"
tap "Add a document"; tap "Choose a file"; wait_ui "card.pdf"; tap "card.pdf"; wait_ui "Store in the vault" || ko "carte non reçue"
E=$(cat expire); ui | grep -qE "$E|$(date -d $E +%d/%m/%Y)|$(date -d $E +%m/%d/%Y)|$(date -d $E '+%b %-d, %Y')" && ok "date d'expiration lue : $E" || ko "date d'expiration non lue"
tap "Store in the vault"; wait_ui "Delete the original?"; tap Keep; wait_ui "Get reminders?" && ok "rappels proposés" || ko "rappels non proposés"; tap "Turn on"
adb shell run-as $P cat shared_prefs/rappels.xml; adb shell "run-as $P grep -c $E shared_prefs/rappels.xml" | grep -q 1 && ok "rappel programmé" || ko "rappel non programmé"
adb root >/dev/null; sleep 4; adb wait-for-device
tap "Add a document"; tap "Scan with the camera"; sleep 8
d(){ ui | grep -o "content-desc=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -o '\[[0-9,]*\]\[[0-9,]*\]' | tr '[],' '   '; }
B=$(d "Take the photo"); [ -z "$B" ] && ko "appareil photo non ouvert"; set -- $B; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2))
wait_ui "Done (1)" && ok "photo prise" || ko "photo non prise"
tap "Done (1)"; wait_ui "Whiten" && ok "page affichée pour recadrage" || ko "page scannée non affichée"
tap Whiten; sleep 2; tap Crop; wait_ui "Place the 4 points" && ok "recadrage ouvert" || ko "recadrage non ouvert"; tap Confirm; wait_ui "Whiten"
tap Continue; wait_ui "Store in the vault" && ok "scan transformé en PDF" || ko "scan non transformé"; tap "Store in the vault"; wait_ui "Document stored\|Add a document"
adb shell content query --uri content://media/external/images/media --projection _id | grep -q "No result" && ok "aucune photo dans la galerie" || ko "photo laissée dans la galerie"
adb shell "run-as $P grep -rlE 'SECRETE|payslip|NATIONALE|IDENTITE' files cache shared_prefs app_webview no_backup databases" 2>/dev/null | grep . && ko "texte lisible trouvé" || ok "texte lu : rien de lisible hors du coffre"

# Étape 3 : glisser d'un document à l'autre, filigrane et dossier
adb shell am force-stop $P; adb shell am start -W -n $P/.MainActivity; wait_ui "Enter your code"; code 482915; wait_ui "Add a document"
S=$(ui | grep -o 'class="android.widget.EditText"[^>]*bounds="[^"]*"' | head -1 | grep -o '\[[0-9,]*\]\[[0-9,]*\]' | tr '[],' '   '); set -- $S; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); sleep 1; adb shell input text "a"; sleep 4; adb shell input keyevent 111; sleep 2
tap "card [^\"]*"; wait_ui "More"; ui | grep -qE 'text="[0-9] / [2-9]"' && ok "position dans la liste" || ko "pas de position dans la liste"
T1=$(ui | grep -oE 'text="[0-9] / [2-9]"'); case "$T1" in *'"1 /'*) adb shell input swipe 900 1200 150 1220 200;; *) adb shell input swipe 150 1200 900 1220 200;; esac; sleep 3
T2=$(ui | grep -oE 'text="[0-9] / [2-9]"'); adb logcat -d | grep -o 'GESTE.*' | head -30; [ -n "$T2" ] && [ "$T1" != "$T2" ] && ok "document suivant avec le doigt : $T1 puis $T2" || ko "glisser sans effet : $T1 $T2"
adb shell input keyevent 4; sleep 2; adb shell am force-stop $P; adb shell am start -W -n $P/.MainActivity; wait_ui "Enter your code"; code 482915; wait_ui "Add a document"
tap "File"; wait_ui "in the order you want"; tap "payslip [^\"]*"; tap "card [^\"]*"; tap "Continue with 2 documents"; wait_ui "Watermark" && ok "dossier ouvert" || ko "dossier non ouvert"; sleep 2
tap "Save a copy"; wait_ui 'text="SAVE"\|text="Save"' || ko "emplacement non proposé"; ui | grep -q 'text="SAVE"' && tap SAVE || tap Save; sleep 6
adb shell ls /sdcard/Download; F=$(adb shell ls /sdcard/Download | grep -i '^File' | head -1 | tr -d '\r'); [ -n "$F" ] && ok "dossier enregistré : $F" || ko "dossier non enregistré"
adb pull "/sdcard/Download/$F" tests/out/dossier.pdf; head -c 5 tests/out/dossier.pdf | grep -q PDF && grep -ac '/Type/Page/' tests/out/dossier.pdf | grep -q '^2$' && ok "PDF de 2 pages" || ko "PDF incorrect"
sudo apt-get install -y -qq poppler-utils >/dev/null 2>&1; pdftoppm -r 50 -png tests/out/dossier.pdf tests/out/dossier && ls -l tests/out/dossier*; echo "IMAGE1 $(pdftoppm -r 42 -jpeg -singlefile tests/out/dossier.pdf - 2>/dev/null | base64 -w0) FIN1"
crashed && ko "plantage" || ok "aucun plantage à l'étape 3"
adb shell input keyevent 3; adb shell settings put global auto_time 0
T=$(date -d "$E -3 months +1 day" +%m%d1200%Y); adb shell date $T; sleep 3
adb shell cmd jobscheduler run -f $P 1; sleep 5
adb shell dumpsys notification --noredact | grep -q "A document expires in 3 months" && ok "notification 3 mois avant" || { adb shell date; ko "pas de notification"; }
crashed && ko "plantage" || ok "aucun plantage à l'étape 2"
exit $N
