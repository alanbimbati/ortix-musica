# Ortix Musica: intento, criteri, decisioni

> Documento "issue-first": finché non esiste un repo GitHub, questa è la issue di riferimento. Committente: Alan.

## Intento

La musica che sta sul telefono, con un'app bella da usare e senza servizi di altri. Fork di
[BoomingMusic](https://github.com/mardous/BoomingMusic) di Christians Martínez Alvarado (mardous), l'app che Alan cita
nel vault. In più: la radio di San Suno da una cartella sincronizzata, ascolti che Ortix Scrobbler registra bene, e lo
stato di Syncthing con le stesse parole delle altre app Ortix.

## Criteri di accettazione

1. Nome Ortix Musica, `it.ortix.musica`, icona propria; GPL-3.0, autore originale e link nell'app e nel README. Nome e logo
   BoomingMusic non sono usati come marchio.
2. Niente Google Play Services, Firebase, Cast o tracciamento, né chiavi API altrui.
3. Ogni uso della rete è spento finché l'utente non lo sceglie, e l'app dice a chi va la richiesta.
4. Restano album, artisti, cartelle, playlist, coda, equalizzatore, testi locali, widget e Android Auto.
5. Modalità Radio: una cartella scelta dall'utente, a caso, senza ripetere fino a esaurimento, brani e parlati alternati.
6. Radio web: si aggiunge a mano un indirizzo.
7. La MediaSession espone titolo, artista, album e durata corretti; i parlati non diventano ascolti in Ortix Scrobbler.
8. Syncthing: `.stfolder` riconosciuto anche nelle cartelle superiori, chiave facoltativa, stato delle cartelle di musica.
   Mai dare per copiato un file non verificato; avviso sui file ignorati; regole diverse prima e dopo Syncthing 2.2.
9. `.stversions` e i temporanei di Syncthing non compaiono mai nella libreria.
10. Playlist esportate in m3u con percorsi relativi.
11. Nessun file musicale cambia o sparisce senza gesto esplicito e conferma, con avviso se la cartella è sincronizzata.
12. Permessi minimi, tema chiaro e scuro, italiano e inglese.
13. Test automatici su Syncthing, Radio e playlist; quelli originali restano verdi. Prova su emulatore AOSP senza Google.

## Base

Versione stabile **1.4.3** (tag `v1.4.3`, `a33943e7`). Il ramo parte tre commit dopo, ma quei commit cambiano solo due modelli di
segnalazione in `.github`: il codice dell'app è identico al tag.

Si parte dalla variante `fdroid`, che ha già la rete spenta e nessuna chiave Last.fm. Le varianti `github` e `playstore` si tolgono.

## La radio di San Suno, com'è oggi

Guardata in sola lettura il 25/12/2026, senza aprire i file con le chiavi.

- **Va in onda solo su Telegram.** `backend/diretta.py` manda il flusso con ffmpeg a uno o più canali, in RTMPS. È un indirizzo di *invio*:
  chi ascolta lo fa dentro Telegram. Nel codice, nel README e nei servizi non c'è alcun server Icecast, HLS o simile.
- **La radio dentro la Mini App non è un flusso.** Il README lo dice: «Qui il server non trasmette niente». Ogni client chiede quale
  casella è in onda e scarica quel pezzo, dentro Telegram.
- Quindi **non c'è un indirizzo pubblico da ascoltare qui**, e non se ne crea uno.
- **Materiale**: `~/Musica/Radio San Suno/` ha una sottocartella per album. I parlati stanno altrove, con nomi `dj-<impronta>.mp3` o
  `stacco-…`. La scaletta alterna un brano e un parlato, sceglie a caso e fa tornare prima ciò che manca da più tempo.

## Decisioni

### Modalità Radio
- La cartella si sceglie fra quelle in cui Android ha trovato musica: nessun permesso in più, e i brani restano quelli della libreria.
- **Parlato** è un file che sta in una sottocartella `Parlati`, `Stacchi`, `Voci`, `DJ` o `Speech`, o il cui nome comincia per `dj-`, `stacco-`, `parlato-`,
  `voce-`, `jingle-`, seguito dal trattino (così «DJ Matrix - …» resta un brano), o con genere `Speech`/`Parlato`. Vale solo dentro la cartella della radio.
- Per averli sul telefono basta mettere i parlati in una sottocartella `Parlati` di una cartella sincronizzata. L'app mostra quanti
  brani e quanti parlati ha riconosciuto.
- Due mazzi separati, ognuno senza ripetizioni fino a esaurimento. Se i parlati sono meno dei brani, il loro mazzo ricomincia prima.
- Ciò che è già uscito si ricorda anche dopo un riavvio, per percorso. La coda si prepara a blocchi, così i file appena
  sincronizzati entrano senza ripartire.
- Copie `.sync-conflict` escluse.
- La coda non si mescola in modalità Radio: l'ordine a caso è già suo, e mescolandola i parlati finirebbero tutti insieme.
- Per tenere l'alternanza dopo un riavvio la coda salvata deve poter contenere due volte lo stesso file. L'originale usava il brano come
  chiave e perdeva i doppioni: ora la chiave è la posizione. Vale anche per la coda normale.

### Radio web
- Solo flussi diretti (`http`, `https`). Le liste `.m3u8`, `.m3u` e `.pls` non sono supportate e l'app lo dice.
- Prima di salvare l'app mostra a quale server si collegherà. Dopo un riavvio una radio web non riparte da sola.

### Ascolti e Ortix Scrobbler
Letto il sorgente (`SessListener.kt`, `MetadataTransforms.android.kt`, `MediaListener.kt`):
- vede la `MediaSession` di sistema: titolo, artista, album, artista dell'album, numero di traccia, durata, stato, posizione;
- **ignora** i metadati con `android.media.metadata.ADVERTISEMENT` diverso da 0, e quelli **senza artista** o senza titolo;
- registra dopo una parte della durata, o dopo 30 secondi se la durata manca.

Quindi un parlato si pubblica con quel segnale e con artista e album **vuoti**, non assenti: se mancano, il lettore li riprende
dalle etichette del file. Una radio web ha artista vuoto: Ortix Scrobbler non la registra.

I parlati restano fuori anche dalla cronologia e dai brani più ascoltati.

### Syncthing
Regole e testi di Ortix File e Ortix Note, con queste differenze:
- Le cartelle si ricavano dai file musicali. Quella con `.stfolder` più vicino, salendo fino alla radice della memoria; se non c'è, la cartella di
  primo livello. Se questa ne contiene già una sincronizzata si scende di un livello, per non proporre una cartella di Syncthing dentro un'altra.
- Il verde «Aggiornata su» compare solo se Syncthing è almeno 2.2, l'altro dispositivo è collegato e **ogni** file audio risulta là,
  controllato uno per uno. Oltre 10.000 file per cartella non si dà mai il verde.
- La chiave è cifrata con Android Keystore ed esclusa dai backup.

### Stato di Syncthing evidente (0.2.0)
Richieste di Alan: lo stato si deve vedere, e ogni brano deve avere la sua icona.
- **Indicatore** fisso in cima alla schermata principale: icona, stato, e quanto manca. Un tocco apre la schermata Syncthing.
- **Icona su ogni riga**: brani, album, artisti, cartelle, playlist, anni, coda, ricerca, pagina iniziale. Su un gruppo vale lo stato peggiore, con il
  numero di brani. Forme e regole sono quelle di Ortix File; in più c'è «presente solo su alcuni», una nuvola con il meno.
- **La spunta** compare solo se tutti gli altri dispositivi della cartella lo confermano adesso. Senza chiave o con Syncthing spento l'icona è sempre
  «non verificabile»; quello che si sapeva resta nei dettagli, con la sua ora.
- **Tocco lungo → Sincronizzazione**: con chi è presente, dove manca, ultimo controllo.
- **Niente servizio in secondo piano.** `SyncMonitor` lavora solo mentre l'app è sullo schermo: una sola connessione in attesa degli eventi di
  Syncthing, un controllo delle cartelle quando cambia qualcosa o ogni minuto, e i brani letti a gruppi di 30, prima quelli visibili. Le righe
  leggono dalla memoria, mai dalla rete. Con lo schermo spento non parte nessuna richiesta.
- **`SyncSource`** è l'interfaccia dietro cui sta la fonte dello stato. Ortix File 0.4.0 potrà diventarne una seconda, senza chiave: non è scritta.
- **Widget** «Musica e Syncthing»: fattibile perché non interroga niente. Riceve lo stato dall'app aperta e mostra l'ora del controllo; con l'app
  chiusa quell'ora invecchia, ed è detto.
- **Colori Ortix** al posto di quelli presi dallo sfondo, che restano come opzione. Fino alla 0.1.2 l'app salvava da sola «colori dallo sfondo: sì»,
  quindi all'aggiornamento quel valore si azzera una volta. Tema chiaro, scuro o nero restano.

### Playlist m3u
- Se tutti i brani stanno in una stessa cartella di Syncthing, il file va nella sua sottocartella `Playlists`; altrimenti in `Music/Playlists`.
- Percorsi relativi, UTF-8, estensione `.m3u`. Riesportando si sostituisce solo un file creato dall'app.

### File musicali
Prima di eliminare un brano, cambiarne i tag o scrivere i testi nel file, l'app chiede conferma e avvisa se la cartella è sincronizzata. Android,
dalla versione 11, chiede una seconda conferma.

### Rete
| Funzione | Destinazione | Scelta |
|---|---|---|
| Testi | lrclib.net, oppure lyrics-api.boidu.dev | Resta, spenta |
| Copertine e foto artisti | api.deezer.com, musicbrainz.org, coverartarchive.org | Resta, spenta |
| Profili per cuffie (AutoEq) | GitHub | Resta, solo su richiesta |
| Radio web | il server scelto dall'utente | Nuova |
| Syncthing | `127.0.0.1` | Nuova, solo con la chiave |
| Lyrically (Apple Music) | lyrics.paxsenix.org, itunes.apple.com | **Tolta**: si presenta ad Apple come un browser e passa da un intermediario |
| Last.fm | ws.audioscrobbler.com | **Tolta**: serve una chiave API dell'autore originale |
| ListenBrainz | api.listenbrainz.org | **Tolto dalla 0.1.1**, su richiesta di Alan: vedi sotto |
| Aggiornamenti | GitHub di BoomingMusic | **Tolti**: proporrebbero l'app originale |

### Ascolti: da ListenBrainz a Ortix Scrobbler (0.1.1)
- Tolti schermata di accesso, interruttori, invio, testi in tutte le lingue. Nessuna dipendenza era solo sua: usava Ktor, che serve ad altro.
- All'avvio l'app cancella token, nome utente e interruttori lasciati dalla 0.1.0. Una coda di ascolti da inviare non è mai esistita: l'invio
  era immediato, e se falliva l'ascolto si perdeva. La pulizia si ripete a ogni avvio perché un backup della 0.1.0 può riportare quei dati.
- Per riconoscerli serve il loro vecchio nome: `OldData.kt` contiene l'unica citazione di ListenBrainz rimasta nel codice e nell'APK.
- Fino alla 0.3.1 un'impostazione apriva Ortix Scrobbler. Dalla 0.5.0 al suo posto c'è lo storico dentro l'app.
- Cronologia e brani più ascoltati restano nell'app.

### Impostazioni (0.5.0)
- **Principale**: ciò che si usa spesso o serve al primo avvio. Cartelle di musica e Syncthing, tema e lingua, cuffie e Bluetooth, testi,
  podcast, storico degli ascolti.
- **Avanzate**: ciò che è raro, tecnico o rischioso. Rete, gesti e schermata del lettore, coda e audio, filtri della libreria, resto
  dell'aspetto, copia e ripristino, blocco della rotazione.
- Cambia solo il posto: chiavi e valori sono quelli di prima, quindi le scelte già fatte restano.

### Lingue
Italiano e inglese. Le altre traduzioni restano nel sorgente, per poter unire gli aggiornamenti dell'originale, ma non nell'APK:
le frasi nuove sarebbero in inglese.

### Artisti
L'originale mostra all'inizio solo chi ha l'etichetta «artista dell'album». Con file che non l'hanno, la sezione risulta vuota: qui l'opzione parte
spenta. Resta nel menu della sezione.

### Codice
Quello originale resta in `com.mardous.booming`, quello nuovo in `it.ortix.musica`: si vede chi ha scritto cosa.

## Misure rispetto all'originale

Originale: BoomingMusic 1.4.3, variante `fdroid`, compilata qui dallo stesso codice e firmata con una chiave di prova. Emulatore AOSP Android 15
x86_64, 2 GB, grafica software; 1229 brani finti. Comandi in `prove/misure.sh` e `prove/avvii.sh`.

| APK | Originale | Ortix Musica |
|---|---|---|
| arm64-v8a | 15,2 MB | 12,2 MB |
| universale | 23,0 MB | 20,0 MB |

I 3 MB in meno sono quasi tutti traduzioni: il codice pesa uguale.

| Avvio a freddo, mediane di 6 | Originale | Ortix Musica |
|---|---|---|
| appena installata, prima e seconda serie | 568 e 481 ms | 552 e 493 ms |
| dopo lo stesso uso, prima e seconda serie | 459 e 465 ms | 467 e 488 ms |

**Avvio: nessun miglioramento.** Nello stesso stato le due app sono vicine, con Ortix Musica più lenta di 8-23 ms dopo l'uso. Una prima misura dava
Ortix Musica più lenta di circa 80 ms: i profili di avvio accumulati nelle due app erano diversi.

| Memoria (PSS), 2 serie da 3 letture | Originale | Ortix Musica |
|---|---|---|
| pagina iniziale | 59-67 MB | 56-64 MB |

Le due fasce si sovrappongono: **non è un miglioramento dimostrato**. Lo scorrimento dei brani è equivalente: 2,6 % di fotogrammi lenti
nell'originale e 3,3-6,5 % qui; una serie dell'originale al 40 % è stata disturbata. Su un telefono vero i numeri saranno diversi.

## Prove fatte
- **Test automatici** (0.1.1): 78 superati, 49 dell'originale e 29 nuovi. Uno usa due Syncthing 2.1.7 veri; la 2.2 è provata con un server finto.
- **Aggiornamento** dalla 0.1.0: `prove/aggiornamento.sh` confronta preferenze e database prima e dopo.
- **Emulatore**: elenco ed esiti in `consegna/RAPPORTO.md`, schermate in `docs/schermate`.

## Ortix (0.3.0, ORTIX-95)

Con Ortix 0.5.0 la schermata Syncthing mostra lo stato della cartella della musica senza chiave, e da lì si chiede di condividerla o di smettere. La conferma è in Ortix. Nessun permesso nuovo; il client (`it/ortix/centro/CentroOrtix.kt`) parla solo con un Ortix firmato con il certificato ufficiale. Icone per brano e widget usano ancora la chiave. Prove nel repo di Ortix, `docs/prove-ortix-95/`.

## Storico degli ascolti (0.4.0, ORTIX-101)

Richiesta di Alan: un'unica app con riproduzione, storico locale e le funzioni di Ortix Scrobbler.

### Criteri di accettazione
- Un ascolto valido si conta una volta sola, anche con pause, salti e dopo un riavvio del processo.
- Registrare, sincronizzare e importare due volte non crea doppioni; due ascolti distinti restano due.
- Funziona senza rete, senza Ortix e senza Ortix Scrobbler.
- L'importazione parte solo da file o cartelle scelti dall'utente, mostra prima che cosa cambia e non li modifica.
- Nessun accesso ai dati privati di altre app, nessuna chiave esportata, nessun Google Play Services.
- Si installa sopra la 0.3.1 senza perdere niente.

### Decisioni
- **Stesso formato dello Scrobbler** (`docs/ascolti-formato.md`): le due app possono condividere una cartella, e lo stesso ascolto visto da
  entrambe conta una volta, perché per il formato sono due dispositivi.
- **File, non database.** Lo storico è in `no_backup/ascolti`: `miei/` si scrive nella cartella condivisa, `altri.jsonl` è ciò che è arrivato.
  Il database dell'app non cambia, quindi l'aggiornamento non ha migrazioni. Qualche decina di migliaia di eventi si rilegge in memoria.
- **Fuori dai backup**, come nello Scrobbler: un identificativo ripristinato altrove vorrebbe dire due scrittori per lo stesso file. La copia
  è la cartella, o l'esportazione.
- **Soglia** dai valori di partenza dello Scrobbler. Si conta il tempo suonato, non la posizione.
- **Riavvio.** L'ascolto in corso si salva ogni 5 secondi; riprende se il lettore torna sullo stesso brano, oltre i primi 5 secondi e non
  più avanti di dove era. Se riparte dall'inizio è un ascolto nuovo.
- **Ortix.** Assegna a ogni app una cartella sola: lo storico sta nella sottocartella `Ascolti` di quella della musica. Stato e condivisione
  riguardano tutta la cartella.
- **Due «cronologie».** Quella di BoomingMusic (brani recenti e più suonati, con la sua regola del 50%) resta com'è: non ha i singoli
  ascolti, quindi non si converte nello storico.

### Fuori perimetro, da decidere
Ascolti di altre app (servirebbe l'accesso alle notifiche, che legge tutte le notifiche del telefono), Last.fm e gli altri servizi online,
regole di correzione e blocco automatiche, riepiloghi periodici, collage, widget delle classifiche.

### Cartelle del catalogo e Ortix come app di base (richiesta di Alan, 28 dicembre 2026)

- La cartella predefinita è `Music`: sta sempre in cima all'elenco, anche vuota. Android la legge da solo, e la libreria mostra anche la musica che sta altrove.
- «Aggiungi una cartella» la fa leggere subito, la toglie da ciò che è nascosto e la tiene in elenco. Se la persona usa «Solo queste cartelle» la
  aggiunge anche lì; se quell'elenco è vuoto non lo riempie, perché nasconderebbe tutto il resto.
- Si condivide cartella per cartella. Il client di Ortix apre la condivisione solo per la cartella assegnata alla musica; per le altre l'app apre
  Ortix e la scelta si fa lì. Per arrivarci con un tocco serve che Ortix accetti un percorso nella richiesta `condividi`.
- Se Ortix manca lo si suggerisce nella pagina iniziale (con «Non ora»), nella schermata Syncthing e nello storico. Ortix non ha una pagina
  pubblica: il tasto spiega dove prenderlo. Quando ci sarà un indirizzo va in `ORTIX_PAGE`, in `ui/OrtixSuggestion.kt`.

## Ascolti delle altre app e addio allo Scrobbler (0.6.0)

Decisione di Alan, 30 dicembre 2026: «Sì, tutto in Musica e ritiro lo Scrobbler».

### Criteri di accettazione
- **Spento in partenza.** Finché non si accende, il servizio è disattivato nel manifesto: Android non lo avvia e non lo elenca nemmeno fra le app
  con accesso alle notifiche. Spegnendolo torna così.
- **Si sceglie quali app.** «Solo quelle scelte» (in partenza, nessuna) oppure «Tutte tranne le escluse». Un'app esclusa non lascia ascolti.
- **Stessa regola** degli ascolti di Musica: metà durata o 4 minuti, tempo suonato davvero, una volta sola anche con pause, aggiornamenti dei dati
  del brano e riavvio del servizio. Il brano riascoltato dall'inizio è un ascolto nuovo.
- **Nessun doppione**: Musica ignora le proprie sessioni; se due sessioni annunciano lo stesso brano conta la prima.
- **Le notifiche non si leggono.** Il servizio non ha codice che le riceva, e da Android 12 chiede al sistema di non consegnarne nessuna. Niente rete.
- «Mantieni la cronologia» spenta vale anche per le altre app.
- **Passaggio da Scrobbler** guidato, con anteprima, ripetibile: la seconda volta aggiunge solo ciò che manca. Lo stesso ascolto visto dalle due app
  conta una volta. Se Scrobbler ha ancora l'accesso alle notifiche, Musica lo dice e porta alla schermata per toglierglielo.
- **Podcast**: le impostazioni mostrano lo stato di sincronizzazione della loro cartella; il backup arriva davvero nella cartella data da Ortix.
- **Android 7.1**: la stessa app si installa, suona e registra anche lì; su Android 8 e oltre non cambia niente.
- L'aggiornamento dalla 0.5.0 conserva tutto.

### Decisioni
- Il codice delle sessioni viene da Ortix Scrobbler 1.2.1 (a sua volta Pano Scrobbler di kawaiiDango, GPL-3.0-or-later): quali app ignorare, le correzioni
  per singola app, gli annunci. Non passano le parti di rete, le notifiche, le regole automatiche e il silenziamento.
- L'elenco parte dalle app che dichiarano di suonare (servizio multimediale); le altre si aggiungono quando aprono una sessione multimediale. Non si chiede
  a Android l'elenco di tutte le app: il manifesto rende visibili quelle con un'icona solo per poter scrivere il nome, invece del
  pacchetto, di quelle sentite.
- **Due sessioni, un ascolto.** Sullo stesso telefono due ascolti dello stesso brano iniziati a meno della soglia l'uno dall'altro non possono
  essere tutti e due validi: il secondo si scarta. Vale fra app diverse e con Musica.
- **Posizione inaffidabile.** Certe app dicono sempre zero. Un ritorno all'inizio conta come riascolto solo se prima l'app aveva detto una
  posizione vera, o se il brano era già arrivato in fondo: meglio un ascolto in meno che uno doppio.
- Lo storico dei file dello Scrobbler si importa e basta: le app possono anche condividere la cartella, il formato è lo stesso.

### Android 7.1
Le parti che mancavano: `java.time` e `Base64` (dalla libreria di compatibilità, già usata nello Scrobbler), il canale delle notifiche, le icone
(quelle adattive sono di Android 8). Il resto è elencato dal controllo `NewApi` di Android Lint, che ora blocca la compilazione se ricompare.

### Contratto 2 di Ortix (0.6.0)

Intento: lo stato della sincronizzazione si legge e si scrive come nelle altre app Ortix, seguendo `CONTRATTO-ORTIX-2.md`
(Ortix 0.9.0). Musica non avvia Syncthing e non condivide niente da sola: chiede, e si conferma in Ortix.

Criteri:
- `it/ortix/centro/CentroOrtix.kt` è la copia identica del client (SHA-256 `b86c24dc…033c2f`), non modificata.
- Titoli brevi e testi dei dispositivi uguali a quelli del contratto; «✓ Sincronizzata» solo con il codice `aggiornata`.
- Con il contratto 2 le altre cartelle che Ortix lascia vedere a Musica compaiono ognuna con il suo stato; «Non condivisa»
  viene prima di ogni altro stato.
- Ortix installato che non risponde: «Ortix non risponde. Aprilo una volta e torna qui; se non basta, aggiornalo.» con «Apri Ortix».
  Ortix di prima della 0.9.0: «Aggiorna Ortix per vedere lo stato di più cartelle.» Una richiesta che non parte: «Non sono
  riuscito ad aprire Ortix. Aprilo e riprova.» Senza Ortix l'app va come prima.
- Conflitti contati, con l'elenco copia–originale; l'app non cancella niente.
- Nessuna lettura del client sul thread principale, nessun permesso nuovo.

Non fatto in questa versione: il tasto «Condividi» su una singola cartella di musica o album (`richiediCondivisioneCartella`):
le cartelle condivise da Ortix si vedono, ma per condividerne una nuova si passa ancora da Ortix.


## Cartella predefinita in Ortix (0.7.0)

Regola di Alan, 30 dicembre 2026: «Tutte le app devono avere la cartella di default su Ortix e la possibilità quindi di condividerla con
qualcuno/altro device».

Intento: storico degli ascolti (con i preferiti dello storico) e dati dei podcast stanno in `Ortix/Musica` dopo una sola conferma in Ortix, e da lì
si condividono. I brani restano dove sono: pesano, e Android li indicizza già. Si condividono a parte, per cartella o album.

### Criteri di accettazione
- **Si propone, non si impone.** Con Ortix installato, e solo a chi non ha mai scelto una cartella né per lo storico né per i podcast e non ne ha una
  assegnata, la pagina iniziale propone `Ortix/Musica`. «Non ora» la toglie e l'app continua come prima; la richiesta resta nello storico e nelle
  impostazioni dei podcast.
- **Chi ha già scelto resta com'è**: cartella scelta a mano, `Music` già assegnata da Ortix, storico fermato con «Smetti». Niente riquadro, niente
  spostamenti.
- **Prima di aprire Ortix si dice che cosa ci va**, compresi gli indirizzi dei podcast, che possono essere privati.
- **Dopo la conferma non serve un altro tocco**: storico e podcast passano insieme alla cartella e la sincronizzazione dei podcast si accende. Vale anche
  se Android chiude Musica mentre si è in Ortix. Se la conferma non arriva, non cambia niente.
- **Copia verificata.** I dati privati restano sul telefono e sono sempre la fonte. Dopo la scrittura si rileggono i file dalla cartella e si confrontano;
  «copiati e riletti» compare solo se tornano. Se qualcosa non torna lo si dice, e si riprova al giro dopo. Ripetere non duplica.
- **Aggiornamento dalla 0.6.0 con dati in memoria privata**: dopo la conferma nella cartella c'è tutto, nell'app non manca e non raddoppia niente.
- **Secondo telefono.** Ortix non assegna da solo la cartella di Musica arrivata da un altro dispositivo: la mette in `Ortix/Musica di <telefono>`. Musica
  la trova, la propone al posto di quella vuota e, dopo la conferma, mostra ascolti e podcast dell'altro telefono uniti ai suoi.
- **«Condividi»** compare per la cartella di Musica (storico e podcast) e, con Ortix 0.9.0 o successivo, su ogni cartella di musica e dentro ogni
  cartella aperta dalla libreria. Musica chiede soltanto: con chi, si decide in Ortix.
- Nessun permesso nuovo, nessuna lettura di Ortix sul thread principale.

### Decisioni
- `richiediCartella` riceve il percorso: per Musica la predefinita di Ortix è `Music`.
- La cartella dell'app si condivide con `richiediCondivisione`, senza titolo proprio; `richiediCondivisioneCartella` serve per le cartelle di musica.
- Le **playlist** non ci vanno in questa versione: contengono percorsi, diversi su ogni telefono, e unirle senza perdere modifiche chiede un formato suo.
