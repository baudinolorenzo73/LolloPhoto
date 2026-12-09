# LolloPhoto Optimizer — Android 0.1.0 (prototipo nativo)

**Oltre il Sentiero — con Lollo**  
Camminare. Osservare. Meravigliarsi.

## Stato

Questo pacchetto contiene un progetto **Android Studio reale**, sviluppato in Kotlin con interfaccia Android nativa. **Non contiene un APK già compilato.** Il codice non è stato compilato né testato su un dispositivo Android in questo ambiente, che non dispone di Android SDK/Gradle. Compila e testa sul PC usando Android Studio o `Compila_APK_Windows.bat`.

**Android 8+**, progettato soprattutto per Android 16 sul tuo Xiaomi. App ID `it.oltreilsentiero.lollophoto`.

## Funzioni presenti nel prototipo

| Funzione | Stato |
|---|---|
| Selezione delle cartelle con SAF | Implementata |
| Lettura ricorsiva JPG, PNG, WebP, HEIC/HEIF dove supportati dal dispositivo | Implementata |
| Valutazione dimensioni senza decodifica integrale | Implementata |
| WebP lossy, qualità manuale 1–100, default 82 | Implementata |
| Foto tradizionali max 1920 px, panorami max 4096 px | Implementata |
| Miniature WebP max 640 px, attivabili | Implementata |
| Crea cartelle `web` e `miniature` nella destinazione selezionata | Implementata |
| Rilevamento GPano per panorama completo/parziale | Implementato via ExifInterface/XMP |
| Ricostruzione e verifica XMP GPano in WebP | Implementata con fallback nel catalogo |
| Catalogo JSON per il sito | Implementato |
| SHA-256 duplicati identici, conserva una copia per gruppo | Implementato |
| Foto simili: dHash, soglia 8, senza spostamento automatico | Implementato — elenco testuale |
| Quarantena duplicati identici con verifica SHA e registro di ripristino | Implementata, da testare con provider SAF reali |
| Ripristino dal registro, senza sovrascrittura | Implementato, da testare con provider SAF reali |
| Interruzione tra i file | Implementata |
| Anteprime affiancate delle fotografie simili | **Non ancora presenti** |
| Ricerche in background con notifiche dopo chiusura app | **Non ancora presenti** |
| Caricamento automatico su Drive / cloud | **Non previsto** |

## Come compilare Windows

### Metodo consigliato: Android Studio

1. Installa Android Studio su Windows (compresi **Android SDK Platform 35** e **Build Tools**).
2. Estrai lo ZIP e apri la cartella `LolloPhoto_Android_v0.1.0` come progetto Gradle.
3. Se Android Studio richiede la distribuzione Gradle, usa la **versione 8.11.1** o esegui prima `Compila_APK_Windows.bat` per scaricarla.
4. Usa **JDK 17 o JDK 21** nelle impostazioni Gradle.
5. Esegui *Build > Build APK(s)*. Il risultato è `app/build/outputs/apk/debug/app-debug.apk`.
6. Installa l'APK sul telefono e prova con una **cartella contenente copie** di 5–10 fotografie, prima della tua cartella principale.

### Metodo BAT

Esegui `Compila_APK_Windows.bat`. Al primo avvio scarica Gradle ufficiale; servono Java nel PATH, Android SDK e Internet per la prima risoluzione delle dipendenze. Non serve avere un Gradle preinstallato. È uno script d'avvio personalizzato, **non** il Gradle Wrapper standard (il JAR del wrapper non è incluso).

Se l'SDK non è rilevato, in Android Studio verifica *SDK Manager* o imposta `ANDROID_HOME` al percorso del tuo SDK, normalmente `%LOCALAPPDATA%\Android\Sdk`.

## Uso dell'applicazione

1. **Scegli origine**: cartella originale delle fotografie (può includere sottocartelle).
2. **Scegli destinazione**: cartella differente, per le copie da usare sul sito.
3. **Analizza**: classifica le foto senza modificarle; file molto grandi vengono esaminati tramite dimensioni/metadata.
4. **Esporta**: scegli qualità (82 predefinito) e miniature. L'app crea automaticamente `web/`, `miniature/` e `catalogo-foto.json` nella destinazione. Gli output già presenti non vengono sovrascritti.
5. **Duplicati identici**: cerca copie byte-per-byte, incluse foto con nomi diversi; confronta i gruppi, indica per ciascuno quale conservare.
6. **Quarantena**: scegli una cartella separata dall'origine, conferma, copia e verifica gli hash prima della rimozione dell'originale in eccesso.
7. **Ripristina**: seleziona la cartella datata `LolloDuplicati_...`, che contiene il file `registro-ripristino.json`; vengono ricreate le copie nell'origine senza sovrascrivere file esistenti. La copia in quarantena rimane per sicurezza.

**Nota sulle cartelle**: Android 11+ limita la scelta di alcune radici (es. directory radice `Download` e `Android/data`). Scegli una sottocartella come `Download/LolloPhotoWeb` o `Pictures/LolloPhotoWeb` usando il selettore Android. Non richiede permessi `MANAGE_EXTERNAL_STORAGE`, root, accesso completo alle fotografie o account.

## GPano e sicurezza

- Vengono ricreati **solo i dati geometrici GPano**, con dimensioni riscalate. EXIF, dati GPS, data di scatto e geolocalizzazione originali non vengono copiati nelle foto WebP.
- Dopo la scrittura XMP nel WebP, l'app prova a rileggerli e controllarli. Se l'XMP non è stato scritto/letto correttamente, lo registra nel log e imposta `gpano_verificato:false` nel catalogo (il file WebP viene comunque generato).
- Per riconoscere una sfera completa servono i metadati GPano: un'immagine con forma 2:1, **senza GPano**, resta solo una candidata e non viene dichiarata completa automaticamente.
- L'elaborazione riduce la risoluzione prima di creare il Bitmap completo; la dimensione delle fotografie non equivale direttamente alla RAM usata. Le immagini fuori limite o non decodificabili vengono saltate e segnalate.
- **Duplicati identici**: SHA-256 conferma copie dello stesso identico contenuto. **Foto simili**: dHash suggerisce solo possibili somiglianze (non autorizza movimenti).
- Per le cartelle sincronizzate con Drive/Dropbox, spostare i file nella quarantena può sincronizzare la modifica nel cloud. Collauda su copie locali prima di operare su archivi importanti.
- La conversione non modifica i file sorgente. Solo la funzione separata **Sposta duplicati** può rimuovere dalla sorgente le copie scelte, dopo copia e verifica.

## Stack e compatibilità di compilazione

- Kotlin (plugin 2.0.21), Android Gradle Plugin 8.9.2, Gradle 8.11.1.
- AndroidX DocumentFile 1.1.0.
- AndroidX ExifInterface 1.4.2.
- `compileSdk=35`, `targetSdk=35`, `minSdk=26`.
- App completamente offline. Senza permesso INTERNET.

## Limiti della prima versione

- L'interfaccia non contiene ancora le anteprime fotografiche affiancate e la selezione avanzata di foto simili.
- Le operazioni girano in thread secondario, ma il ciclo di vita non è ancora gestito da un *Foreground Service*: non chiudere l'app durante l'elaborazione. Sul telefono prova prima con 5–10 immagini.
- Il ripristino può dipendere dal supporto del provider di archiviazione per i documenti SAF: è da verificare su Android 16 e con i file cloud.
- Conversione WebP e metadati GPano sono da convalidare anche con il visualizzatore 360° del sito, oltre ai controlli sul file locale.
- Non promette automaticamente la compatibilità 360° con Google Foto: alcuni servizi riconoscono sfere solo in JPEG.
- Non è stato eseguito un build APK in questo ambiente.

## Documentazione tecnica

- https://developer.android.com/training/data-storage/shared/documents-files
- https://developer.android.com/reference/android/graphics/Bitmap.CompressFormat
- https://developer.android.com/reference/androidx/exifinterface/media/ExifInterface
