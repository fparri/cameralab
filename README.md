# NightStack Camera2 Lab 0.1.0

Applicazione diagnostica Android indipendente da NightStack 0.16.0. Package `it.nightstack.camera2lab`, Java 17, API 29+, compile/target 36. Nessuna libreria di terze parti, nessuna autorizzazione Internet, niente RAW/DNG necessario. Il firmware non viene modificato. Non è un'app fotografica destinata all'uso quotidiano.

## Compilazione e installazione

1. Crea un repository GitHub separato da NightStack. Estrai questo ZIP e carica **il contenuto** della cartella `Camera2Lab`, inclusa `.github`, alla radice del repository.
2. Apri Actions → Build Camera2 Lab → esegui il workflow (parte anche al push).
3. Scarica l'artifact `Camera2Lab-0.1.0-APK`, estrailo e installa `app-debug.apk` sul telefono. È un APK debug firmato automaticamente, non richiede segreti o la chiave di NightStack. L'app si installa a fianco di NightStack. Se ricompili su un runner diverso, la chiave debug può cambiare: in quel caso disinstalla solo Camera2 Lab prima di installare la nuova build (prima salva eventuali report non esportati).

Compilazione locale: Android SDK con `platforms;android-36` e `build-tools;35.0.0`, JDK 17, Gradle 8.13 e AGP 8.13.2. Impostare `ANDROID_HOME` oppure `local.properties` e lanciare `gradle :app:assembleDebug` (anche in CMD). Non è incluso il wrapper: la CI installa Gradle. `bash tests/run.sh` esegue i test JVM indipendenti da Android.

## Primo test consigliato: Samsung A32 5G

- Autorizza la fotocamera. Seleziona ID **0** (posteriore, LIMITED) e **4000 × 3000 / 12 MP**.
- Usa una scena in penombra con scritte, superfici uniformi e qualche riflesso. Appoggia il telefono o usa un supporto, senza spostarlo. Non cambiare illuminazione durante la prova.
- Tocca `Inquadra · scatto di prova` per un'immagine di inquadratura a risoluzione selezionata (non è un'anteprima live e non viene esportata).
- Seleziona `Completo · esposizione, raffica, ISP` e tocca `Avvia test`. Tieni l'app in primo piano; lo schermo resta acceso. Se vuoi ridurre la dimensione dello ZIP, scegli prima `Esposizione e ISO`.
- Al termine trovi `Camera2Lab_*.zip` in `Download/Camera2Lab/`. Invia lo ZIP originale. Il bottone Condividi apre il normale selettore Android. Se lo ZIP non viene pubblicato, l'app conserva i temporanei e offre `Riprova esportazione ZIP` nella stessa sessione. Non chiudere l'app o svuotare la cache prima di riuscire a esportare.
- Se il driver rifiuta il 12 MP, invia comunque il report di errore e riprova a 2560 × 1920 o 1440 × 1080. Non c'è riduzione silenziosa della risoluzione. Il test non presuppone che tutti gli ID esposti siano realmente apribili.

### Protocollo completo

1. Inventario di tutti gli ID: livello, capacità, chiavi standard/vendor, formati e dimensioni normali/ad alta risoluzione, min frame duration/stall, estensioni Camera2 Night/HDR e altre eventuali (API 31+). La presenza dell'estensione è solo una dichiarazione: non viene effettuato uno scatto tramite CameraExtensionSession.
2. Apertura dell'ID scelto e sessione con una sola Surface YUV, senza display concorrente. Tentativo di AE/AF con richieste ripetute, tempo limitato, quindi scatto automatico di riferimento. Se la ripetizione non è supportata, viene tentato uno scatto singolo e registrata l'anomalia.
3. Richieste manuali AE OFF: 60/100/200/300/400 ms a ISO 3200, poi 400 ms a ISO 1600 e 800. Solo parametri entro range dichiarato; sono richieste le chiavi e AE OFF, ma **non** il flag MANUAL_SENSOR. Nessuna estensione vendor viene scritta. Se disponibile, frame duration richiesta almeno pari all'esposizione e al minimo dello stream, entro il massimo dichiarato.
4. Una raffica `captureBurst` di otto immagini, con la coppia manuale più lunga che ha avuto metadati coerenti, risoluzione corretta e associazione timestamp; a parità di tempo preferisce ISO più elevato. Altrimenti usa AE automatica, indicata nel report. Nel protocollo solo raffica effettua uno sweep breve (400/200/60 ms a ISO 3200) prima del burst.
5. Test ISP: NOISE_REDUCTION (OFF, FAST, HIGH_QUALITY, MINIMAL), EDGE (OFF, FAST, HIGH_QUALITY) e TONEMAP (FAST/HIGH_QUALITY), limitati ai valori e alle chiavi dichiarati. Se possibile mantengono la coppia manuale verificata; altrimenti AE automatica. Le curve personalizzate non sono testate in questa versione. Il risultato dei controlli è registrato, non assunto.

Il protocollo completo può produrre fino a 25 immagini. A 12 MP un buffer NV21 è esattamente 18 MB: circa 450 MB di soli YUV al massimo, oltre ai JPEG e allo ZIP. Il preflight usa un budget prudenziale di circa 1,4 GB liberi; la modalità esposizione/ISO usa un budget più piccolo. Un buffer oltre 48 MiB viene rifiutato per prudenza. Interruzione e timeout producono, quando possibile, un report parziale; le foto già associate vengono conservate. Uscire dall'app richiede l'annullamento; non è un servizio in background.

## Formato archivio

```
report.json
auto_baseline/frame_01.nv21
auto_baseline/frame_01.jpg
manual_60ms_iso3200/frame_01.nv21
...
burst_8/frame_01.nv21
...
isp_noise_0/frame_01.nv21
```

- `report.json`: inventario, richieste effettivamente costruite, risultati Camera2, errori/timeout, frame associati, orientamento, crop, stride, dimensioni e istogramma Y. I metadati e le immagini sono associati esclusivamente tramite `SENSOR_TIMESTAMP == Image.getTimestamp()`; senza corrispondenza non si inventano associazioni. Le immagini extra o non associate vengono scartate e conteggiate.
- `.nv21`: Y seguito da VU interlacciato, ricostruito dai tre piani `YUV_420_888` con row/pixel stride e crop. Conserva i campioni a 8 bit senza JPEG, rotazione o modifica di range. Non è RAW del sensore. Il layout è compatibile concettualmente con il percorso NV21 di NightStack; il report del Lab è diverso dal suo benchmark e il replay diretto richiederà un adattatore.
- `.jpg`: copia di visualizzazione tramite `YuvImage`, orientata via EXIF secondo l'orientamento del sensore (app in verticale; niente mirroring). Non è il JPEG nativo del driver e non è un riferimento assoluto per la calibrazione cromatica. La sorgente da usare per la futura fusione è NV21.
- `captureAndBufferWriteMs` comprende preparazione delle richieste, latenza, associazione e scrittura dei buffer; non equivale al tempo di esposizione. `sensorTimestampFps` deriva dai timestamp di tutti i frame associati, non da un cronometro UI; `frameIntervalsMs` rivela irregolarità. Il timing di JPEG e analisi è separato dal timestamp sensore.
- `manualVerdict=coerente`: il risultato dichiara AE OFF, esposizione entro max(10%, 2 ms) e ISO entro max(10%, 20). `non_coerente` e `metadati_incompleti` sono distinti. Il verdetto non dimostra che il driver abbia davvero integrato luce per quel tempo: confrontare anche le immagini e i valori Y a scena invariata. `yStdSpatial` comprende texture, non è rumore puro; le differenze temporali su gradienti deboli sono indicative e non corrette per movimento o variazioni AE. Non sono una misura calibrata di SNR.

## Criteri decisionali per NightStack

- Se ID 0 a 12 MP restituisce otto YUV correttamente associati, il percorso Camera2 YUV è candidabile alla futura integrazione anche con AE automatica.
- Se 400 ms/ISO 3200 risultano coerenti nei metadati e la luminosità varia in modo plausibile rispetto a 60/100/200 ms a ISO costante, sperimentare una raffica Camera2 manuale Notte. Verificare poi mosso, tempo, rumore e confronto con GCam Go. La coincidenza EXIF non è prova di qualità equivalente.
- Se manuale fallisce, conservare Camera2 automatico se valido e Camera1 come fallback. Nessun parametro vendor non documentato è forzato.

Riferimenti Android: https://developer.android.com/reference/android/hardware/camera2/CaptureRequest ; https://developer.android.com/reference/android/hardware/camera2/params/StreamConfigurationMap ; https://developer.android.com/reference/android/hardware/camera2/CameraDevice .

Privacy: nessuna trasmissione automatica, nessun servizio Internet. Il report contiene caratteristiche hardware e metadati del driver (anche vendor), e le immagini possono contenere dati personali. Condividere volontariamente dopo verifica.

Limiti di questa build: il dispositivo e l'SDK Android non sono disponibili nell'ambiente di sviluppo; solo test JVM e parsing Java/XML sono stati eseguiti localmente. La CI è predisposta per compilazione Android e lint; non è stata eseguita qui. Le acquisizioni e l'interfaccia devono essere collaudate sul telefono. NightStack 0.16.0 rimane immutata.
