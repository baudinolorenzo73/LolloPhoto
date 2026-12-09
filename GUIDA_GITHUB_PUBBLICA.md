# LolloPhoto Android 0.1.0 — GitHub Actions e Pubblica

Questa è una variante del pacchetto Android v0.1.0, con **workflow di compilazione su GitHub**. Il codice Kotlin dell’app non è stato modificato. La compilazione effettiva non è ancora stata collaudata su GitHub.

## Pubblicazione tramite Pubblica

1. In **Pubblica 3.21.11**, usa **Seleziona progetto ZIP** e indica direttamente il nuovo pacchetto `LolloPhoto_Android_v0.1.0_Pubblica_COMPATIBILE.zip`. Ora sono presenti `gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar` e `gradle/wrapper/gradle-wrapper.properties` nella radice; se pubblichi manualmente il repository, estrai lo ZIP mantenendo la struttura.
2. In **Pubblica**, scegli la pubblicazione **dei file sorgenti su GitHub**, non la pubblicazione di un sito HTML/PWA. Carica anche la cartella nascosta `.github/workflows/`. Se Pubblica ignora le cartelle nascoste, inserisci manualmente il workflow GitHub oppure modifica Pubblica.
3. Pubblica sul branch `main` (o `master`) in un repository dedicato, ad esempio `LolloPhoto-Android`. Non pubblicare credenziali, token o keystore.
4. Apri GitHub → Repository → **Actions** → **Compila LolloPhoto APK**. Il workflow parte a ogni push su `main`/`master`. Puoi anche usare **Run workflow**.
5. Se l'azione termina con il segno verde: apri la singola esecuzione e, in basso, sezione **Artifacts** → scarica `LolloPhoto-Android-debug-apk` → estrai `app-debug.apk`.
6. Per i primi test, installa l'APK debug su Android e prova il programma con 5–10 fotografie di prova, evitando i comandi di spostamento dei duplicati sul tuo archivio reale.

## Cosa fa il workflow

- Prepara JDK 17 e Android SDK 35.
- Usa Gradle **8.11.1** e Android Gradle Plugin **8.9.2**, come nel progetto.
- Esegue `:app:assembleDebug`.
- Pubblica **solo un APK debug** tra gli artifact di GitHub; **non** pubblica automaticamente sul Play Store e non crea una release firmata per la distribuzione.

## Importante

Ora il Wrapper è completo e contiene il JAR ufficiale verificato tramite SHA-256. Il workflow usa `bash ./gradlew` e non Gradle globale; se Pubblica comprime i sorgenti in una sottocartella, GitHub Actions non troverà il progetto e non avvierà la compilazione.

Nessun APK è stato compilato né testato in questo ambiente. Se la prima esecuzione fallisce, apri la singola esecuzione in **Actions**, poi la sezione **Compila APK debug** e usa i messaggi di errore per correggere il progetto.

## Struttura attesa del repository

```text
.github/workflows/compila-apk.yml
app/src/main/...
app/build.gradle.kts
build.gradle.kts
settings.gradle.kts
gradle.properties
gradle/wrapper/gradle-wrapper.properties
gradle/wrapper/gradle-wrapper.jar
gradlew
gradlew.bat
```
