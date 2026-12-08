# Tratto

App Android per prendere appunti a mano su tablet con la penna: quaderni, lavagna infinita, testo, forme, audio e PDF.

**Versione attuale: 0.5.** Scarica l'APK dalle [Release](../../releases). Le novità di ogni versione sono in [CHANGELOG.md](CHANGELOG.md).

Esiste anche una [versione libera](https://github.com/PACIOCS/Tratto-FOSS) senza librerie proprietarie, pensata per F-Droid.

## Funzioni

### Scrittura
- **Penne:** 10 tipi (biro, stilografica, pennello, pennarello, matita, gesso, arcobaleno, galassia, glitter, neon), tavolozza completa, spessori regolabili, penne preferite, sensibilità alla pressione.
- **Palm rejection:** con la penna attiva il dito serve solo a scorrere e zoomare, e il palmo appoggiato viene ignorato. Il tasto laterale della penna fa da gomma.
- **Evidenziatore** sotto l'inchiostro, con linea dritta automatica.
- **Gomme:** parziale, tratto intero o solo evidenziatore.
- **Forme precise:** linee, frecce, rettangoli, triangoli, cerchi, ellissi e poligoni riconosciuti a fine tratto.
- **Lazo:** sposta, ridimensiona, ruota, copia, duplica, ricolora ed elimina la selezione, oppure la converte in testo.
- **Righello** spostabile e ruotabile, con scala in centimetri e angolo.
- **Puntatore laser**, **finestra di zoom** per scrivere ingrandito, annulla e ripeti anche con tocco a due o tre dita.

### Testo
- Caselle di testo ridimensionabili, allineate da sole alle righe e ai quadretti del foglio.
- Barra di formattazione sopra la tastiera: font, grandezza, colore, grassetto, corsivo, sottolineato, barrato, evidenziatore, liste (di controllo, puntate, numerate), rientri e allineamento.

### Fogli
- **56 modelli** in 9 categorie: righe, quadretti, puntini, quaderni di scuola, lavagne da gesso, planner, verbali, habit tracker, pentagramma, tablatura, storyboard, fumetti e altro.
- **Lavagna infinita** che si allarga in tutte le direzioni.
- 12 colori di carta e 5 formati di pagina, modello predefinito e apertura rapida delle nuove note.
- Scorrimento verticale o orizzontale delle pagine, due note affiancate.

### Note e libreria
- Materie e divisori per organizzare le note, con selezione multipla e trascinamento.
- Ricerca anche nelle parole scritte a mano.
- Registrazione audio sincronizzata con la scrittura.
- Scansione documenti dalla fotocamera, importazione ed esportazione PDF, condivisione come immagine.
- Backup e ripristino di tutte le note in un file ZIP.

### Aspetto
- Modalità chiara o scura, con inversione dei colori dei fogli che mantiene le tinte.
- Barra degli strumenti spostabile, con 8 posizioni di aggancio.
- Impostazioni complete per penna, forme, gesti, pagine, audio e riconoscimento della scrittura.

## Installazione

1. Scarica l'ultimo `Tratto-X.Y.apk` dalle [Release](../../releases).
2. Aprilo sul tablet e consenti "Installa app sconosciute" quando Android lo chiede.
3. Le nuove versioni si installano sopra le vecchie e le note restano.

Requisiti: Android 10 o successivo. Il riconoscimento della scrittura e la scansione dei documenti richiedono i servizi Google Play.

## Compilare dal codice

Serve il JDK 21 e l'Android SDK (compileSdk 37). Il percorso dell'SDK va in `local.properties`:

```properties
sdk.dir=C:/Users/<utente>/AppData/Local/Android/Sdk
```

Poi:

```sh
./gradlew assembleRelease
```

L'APK esce in `app/build/outputs/apk/release/` ed è firmato con la chiave di debug.

### Struttura

- Java puro, senza AndroidX. Package `dev.paciocs.tratto`, minSdk 29.
- Uniche dipendenze esterne: ML Kit per il riconoscimento della scrittura e la scansione dei documenti.
- Il codice è in `app/src/main/java/dev/paciocs/tratto/`. I file principali:
  - `CanvasView` e `Renderer`: la tela e il disegno;
  - `EditorActivity`: l'editor;
  - `MainActivity`: la libreria;
  - `Templates`: i modelli di carta;
  - `NoteStore`: il salvataggio.

## Licenza

Rilasciato con licenza [MIT](LICENSE).
