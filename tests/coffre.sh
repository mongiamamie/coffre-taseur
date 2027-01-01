#!/bin/bash
# Test du chiffrement, sans téléphone ni Android.
set -e; cd "$(dirname "$0")/.."; S=app/src/main/java/io/github/isaacbentura/coffretaseur; O=$(mktemp -d)
javac -encoding UTF-8 -d "$O" $S/Crypto.java $S/Blob.java $S/Vault.java $S/Imaging.java $S/Due.java tests/CoffreTest.java
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "$O" io.github.isaacbentura.coffretaseur.CoffreTest
