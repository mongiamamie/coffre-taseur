# Coffre Taseur
Coffre-fort de documents pour Android (10 et plus), en français et en anglais. Sans accès à Internet.

- `Vault.java`, `Blob.java`, `Crypto.java` : le coffre (AES-256-GCM, une clé par fichier). Ne dépendent pas d'Android.
- `Device.java` : clé matérielle du téléphone, empreinte, limite d'essais.
- `MainActivity.java`, `Viewer.java`, `ShareProvider.java` : écran, lecture et partage, sans copie lisible sur le téléphone.
- `assets/index.html` : toute l'interface.

## Tests
- Chiffrement : `bash tests/coffre.sh`
- Écrans : `cd tests && npm i && node ecrans.mjs`
- Émulateur : lancé par GitHub à chaque envoi, comme la compilation de l'APK.

`app/test.keystore` est une clé publique, pour les essais uniquement. Google Play demande une clé privée.
