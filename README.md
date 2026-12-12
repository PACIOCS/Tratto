# Tratto

<!-- avviso-build-esterna -->
> **Build non ufficiale.** Questa repository pubblica contiene una versione di Tratto compilata e distribuita esternamente: non è la versione originale. La versione ufficiale è mantenuta in un repository separato.
<!-- /avviso-build-esterna -->

App Android per prendere appunti a mano su tablet con la penna: quaderni, lavagna infinita, testo, forme, audio e PDF.

**Versione attuale: 1.7.** Scarica l'APK dalle [Release](../../releases). Le novità di ogni versione sono in [CHANGELOG.md](CHANGELOG.md).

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

## Come mettere un plugin

I plugin aggiungono a Tratto **elementi** da inserire nelle note (riquadri, tabelle, checklist, frecce…), **carte**
per le pagine, **penne** pronte, **strumenti di studio** che scrivono il risultato nella nota, tavolozze di colori e
blocchi e basi per le mappe. Sono solo dati, niente codice: quello che mettono in una nota diventa tratti, testi e
pagine normali, che si modificano come il resto e restano anche togliendo il plugin. Arrivano dalla
raccolta della comunità [PACIOCS/Tratto-Plugins](https://github.com/PACIOCS/Tratto-Plugins): ogni plugin viene
controllato da un bot e approvato dal maintainer, e l'app lo ricontrolla prima di installarlo.

**Installarne uno**

1. Apri **Impostazioni › Plugin** (oppure **Plugin** nella barra laterale).
2. Cerca o filtra per tipo e tocca **Installa**.
3. Elementi e strumenti di studio sono nel menu **Inserisci** della nota, le carte nella scelta della carta
   (categoria **Dai plugin**), le penne nella scelta del tipo di tratto.
4. Dalla stessa schermata puoi aggiornarli, disattivarli o rimuoverli.

Per provare un plugin che stai scrivendo: **Plugin › ⋮ › Prova un plugin da file**.

**Proporne uno**

Fai un fork di [Tratto-Plugins](https://github.com/PACIOCS/Tratto-Plugins), aggiungi `plugins/<id>/plugin.json` e apri
una pull request: il bot ti risponde con l'esito dei controlli. La guida passo passo, con un esempio per ogni tipo
è nel [README](https://github.com/PACIOCS/Tratto-Plugins#come-mettere-un-plugin) e in
[CONTRIBUTING.md](https://github.com/PACIOCS/Tratto-Plugins/blob/main/CONTRIBUTING.md) della raccolta.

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
