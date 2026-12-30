# Podcast in Ortix Musica (attività 106, approvata da Alan)

Una scheda **Podcast** dentro Ortix Musica, con il motore dati di [AntennaPod](https://github.com/AntennaPod/AntennaPod)
**3.13.0** (`01a0ae4`, GPL-3.0-only, come Ortix Musica). Senza account, senza servizi Google, senza rete finché non la si sceglie.

## Che cosa si riusa, e perché

**Riusati senza modifiche**, in `antennapod/` con gli stessi percorsi del progetto originale (aggiornabili con
`utils/antennapod.sh <tag>`, che ricopia solo `src/main`):

| Modulo | A che cosa serve |
|---|---|
| `model`, `event` | feed, episodi, preferenze per podcast |
| `parser/feed`, `parser/media` | lettura RSS/Atom, capitoli |
| `storage/database` | database di AntennaPod: coda, preferiti, stato, posizione, aggiornamento degli schemi vecchi |
| `storage/preferences`, `system`, `ui/app-start-intent` | dipendenze del database |
| `storage/importexport` (solo le classi OPML) | importazione ed esportazione OPML |
| `net/common`, `net/ssl`, i due `service-interface` | client HTTP con autenticazione e reindirizzamenti |

Usare lo stesso database rende la **migrazione da un backup di AntennaPod** esatta: è lo stesso file, e gli schemi vecchi li
aggiorna il codice originale.

**Non riusati: schermate, servizio di riproduzione, scaricamento.** In AntennaPod stanno in `app`, `ui/*` e `playback/service`
(circa 30.000 righe), legati alla sua attività principale, alle sue risorse, a Glide, RxJava, widget e Cast: innestarli vorrebbe
dire portare un'app dentro l'app e riscriverne i punti di aggancio a ogni aggiornamento. Si scrivono piccoli in
`it.ortix.musica.podcast` (Compose e Media3, già presenti), con **la stessa navigazione di AntennaPod**: Coda, Novità, Episodi,
Iscrizioni, poi Download e Preferiti; scheda del podcast, scheda dell'episodio, lettore in basso. Stessi nomi e stesse azioni.
Non è una riscrittura di AntennaPod: dati, formati e regole restano i suoi.

- **Riproduzione**: un servizio proprio, separato da quello della musica. Il `PlaybackService` di BoomingMusic non si tocca e
  la coda della musica resta com'è; il cambio di audio mette in pausa l'altro. Gli episodi si dichiarano `ADVERTISEMENT`, così
  Ortix Scrobbler non li conta.
- **Rete**: un interruttore, spento. Acceso dall'utente, contatta solo i server dei feed (elenco, episodi, copertine).
  Aggiornamento automatico a parte, spento.
- **Registri**: nelle versioni release R8 toglie tutte le chiamate di log dal codice di AntennaPod, che scrive indirizzi.
  Il codice Ortix non scrive indirizzi né credenziali.

## File sincronizzati (versione 1)

Nella cartella Ortix (quella assegnata da Ortix, o scelta dall'utente), sottocartella `Podcast/`:

    Podcast/stato-<dispositivo>.json     ogni dispositivo scrive solo il proprio
    Podcast/backup/<dispositivo>-AAAA-MM-GG.json
    Podcast/audio/<impronta>.<est>       solo se si sceglie di sincronizzare l'audio (spento)
    Podcast/audio/.nomedia               gli episodi non diventano brani della libreria, né ascolti nello storico

`<dispositivo>`: 10 caratteri casuali, tenuti fuori dai backup. Scrittura atomica: file temporaneo, poi rinomina.

```json
{"formato":"ortix-podcast","v":1,"dispositivo":"3fa94c01be","voci":[
  {"k":["sub","https://esempio/feed.xml"],"v":"1","t":1798099200000,"d":"3fa94c01be"},
  {"k":["pos","https://esempio/feed.xml","guid-12"],"v":"95000","t":1798099300000,"d":"3fa94c01be"},
  {"k":["queue","https://esempio/feed.xml","guid-12"],"v":null,"t":1798099400000,"d":"b21c77e0d4"}]}
```

- Una voce è un solo dato: iscrizione (`sub`), titolo (`name`), una singola impostazione del podcast (`pref`), ascoltato
  (`played`), posizione (`pos`), preferito (`fav`), posto in coda (`queue`), impostazione generale dei podcast (`set`).
  Si identificano con l'indirizzo del feed e il `guid` dell'episodio (in mancanza,
  l'indirizzo dell'audio): niente identificativi locali, quindi niente doppioni.
- **Unione**: per ogni chiave vince `t` maggiore, a parità `d` maggiore, poi il valore. Il risultato non dipende dall'ordine.
  Si leggono anche le copie `.sync-conflict`.
- **Cancellazioni**: `"v": null` è una lapide e vale come ogni altra voce; non si scarta.
- **Modifiche locali**: si confronta il database con l'ultima fotografia applicata; solo ciò che è cambiato prende un `t`
  nuovo (mai minore di quelli già visti). Ciò che non si è potuto applicare (episodio non ancora scaricato dal feed) resta
  nel file e non diventa una cancellazione.
- **Primo collegamento** (o database appena importato): non si scavalca lo stato comune; entra solo ciò che non conosce.
- Le **password dei feed non entrano** nei file sincronizzati. Gli indirizzi sì, e possono contenere chiavi private: prima di
  attivare la sincronizzazione o esportare, l'app lo dice.
- Un file con `v` più alta si ignora e si segnala.

**Backup giornaliero**: stessa forma, con tutte le voci, in `Podcast/backup/` (ultimi 7 per dispositivo). Si ripristina
scegliendo il file, anche da un'installazione nuova: ciò che contiene torna e vince anche su cancellazioni successive, ciò
che non contiene resta. Non contiene password né audio. Senza cartella non c'è backup, e l'app lo dice.

**Rete**: spenta finché non la si consente. Gli episodi si scaricano solo su Wi-Fi o altre reti non a consumo; con «Scarica gli
episodi anche con i dati mobili» anche sulle altre, e la scelta vale pure per quelli già in attesa. Se la rete giusta manca lo
scaricamento si ferma e riprende da dov'era. L'ascolto in streaming e l'aggiornamento dei feed usano la rete che c'è.

**Impostazioni**: si aprono dalla scheda Podcast e dalle Impostazioni dell'app. In vista: rete, velocità, cartella,
sincronizzazione e importazione. In Avanzate: secondi avanti e indietro, eliminazione dopo l'ascolto, audio nella cartella,
backup a mano, ripristino, esportazione.

**Migrazione da AntennaPod**: si sceglie il file `.db` esportato. Si controlla che sia un database di AntennaPod non più
nuovo di quello supportato, e **sostituisce** i podcast presenti (come in AntennaPod), dopo conferma. L'audio scaricato non è
nel backup: gli episodi risultano da scaricare.

## Criteri di accettazione

1. Scheda Podcast con iscrizioni, episodi, coda, preferiti, scaricati; ripresa dal punto, velocità, timer.
2. OPML importato senza doppioni, anche due volte; backup di AntennaPod migrato con coda, preferiti, ascoltati, posizioni.
3. Due dispositivi convergono allo stesso stato in qualunque ordine, con conflitti e cancellazioni.
4. Ripristino di un backup su installazione pulita.
5. Episodi scaricati ascoltabili senza rete; audio non sincronizzato se non lo si sceglie.
6. Aggiornando da Musica 0.3.1 la libreria musicale resta intatta.
7. Nessun Play Services, account, indirizzo o password nei registri della release.

## Rischi

- Aggiornamenti di AntennaPod che cambiano le interfacce: la copia è senza modifiche, gli errori si vedono in compilazione.
- `net/common/RedirectChecker` non compila con OkHttp 5 e nessuno lo chiama: è escluso dalla compilazione, non modificato.
- Versioni diverse (OkHttp 5, commons-io, jsoup più nuovi che in AntennaPod): provate da test e compilazione.
- Feed che cambiano i `guid`: l'episodio risulta nuovo; lo stato vecchio resta nel file.
- Orologi sbagliati fra dispositivi: `t` non torna indietro, ma un orologio molto avanti vince a lungo.
- Fusione con l'attività 101 (workspace `blenny`): punti di contatto in `app/build.gradle.kts` (versione, dipendenze),
  `AndroidManifest.xml`, `graph_main.xml`, schermata principale, `componenti.json`. Qui la versione è 0.5.0 (codice 8), perché
  blenny usa 0.4.0 (7). Entrambe scrivono nella cartella Ortix, in file diversi. `PlaybackService` non è toccato.

## Tappe

1. AntennaPod incluso, OPML, iscrizioni, episodi, riproduzione con ripresa, coda, scaricamenti.
2. Migrazione dal backup di AntennaPod.
3. Sincronizzazione.
4. Backup giornaliero e ripristino; prove in emulatore.
