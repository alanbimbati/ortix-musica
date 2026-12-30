# Ortix Musica

Lettore di musica per Android: album, artisti, cartelle, playlist, equalizzatore, testi, widget. In più una **radio** fatta con una
cartella tua, e lo stato di **Syncthing**. Senza servizi Google, senza tracciamento, e senza rete finché non la scegli tu.

*(English below)*

## Da dove viene

Ortix Musica è un fork di **[BoomingMusic](https://github.com/mardous/BoomingMusic)**, versione 1.4.3, di
**Christians Martínez Alvarado ([mardous](https://github.com/mardous))**. Quasi tutto quello che vedi è lavoro suo e di chi ha
contribuito. BoomingMusic si basa a sua volta su [Retro Music Player](https://github.com/RetroMusicPlayer/RetroMusicPlayer).

Non è la versione ufficiale e l'autore originale non la segue: i problemi di Ortix Musica non vanno segnalati a lui. Per sostenere il suo
lavoro: [ko-fi.com/christiaam](https://ko-fi.com/christiaam). Nome e logo di BoomingMusic non sono usati.

## Che cosa cambia

**Nuovo**
- **Storico degli ascolti** (0.4.0), al posto di un'app a parte: recenti, classifiche per periodo, preferiti, correzioni, importazione ed
  esportazione. Funziona senza rete. Con una cartella sincronizzata (quella che Ortix assegna alla musica, o una scelta da te) lo storico è
  uguale sugli altri dispositivi, nello stesso [formato](docs/ascolti-formato.md) di Ortix Scrobbler. Di suo registra ciò che suona questa app; dalla 0.6.0, se lo accendi, anche ciò che suonano le altre app che
  scegli (serve l’accesso alle notifiche, che non vengono lette), e si importa lo storico di Ortix Scrobbler.
- **Radio**: scegli una cartella e l'app la suona a caso, senza ripetere un brano finché non sono passati tutti. Alterna brani e parlati,
  se li riconosce, e i parlati non contano come ascolti.
- **Radio web**: aggiungi a mano l'indirizzo di un flusso. L'app dice a quale server si collega prima di salvarlo.
- **Syncthing**: un indicatore sempre visibile nella schermata principale e un'icona accanto a ogni brano, album, artista, cartella e playlist. Con la
  chiave, facoltativa, dice su quali dispositivi c'è ogni brano; senza, dice solo che non si può verificare. Si controlla solo ad app aperta.
- **Podcast** (dalla 0.5.0): iscrizioni, episodi, coda, preferiti, scaricati, ripresa, velocità e timer; importazione OPML e
  dal database di [AntennaPod](https://github.com/AntennaPod/AntennaPod); sincronizzazione e backup giornaliero nella cartella
  Ortix, senza account. Il motore è quello di AntennaPod 3.13.0 (GPL-3.0), dei suoi contributori: `antennapod/`, con
  `LICENSE` e `CONTRIBUTORS.md`. Non è una versione ufficiale di AntennaPod. Vedi [docs/podcast.md](docs/podcast.md).
- **Widget** di riproduzione con l'ultimo stato di Syncthing e la sua ora.
- **Cartelle**: la musica in `Music` compare da sola, e si possono aggiungere altre cartelle. Ognuna si condivide, o no, per conto suo. Se manca
  Ortix, che ha Syncthing dentro, l'app lo suggerisce.
- **Playlist m3u** con percorsi relativi, salvate nella cartella sincronizzata: funzionano anche sugli altri dispositivi.
- **Conferma** prima di modificare o eliminare un file musicale, con avviso se la cartella è sincronizzata.

**Tolto**
- Last.fm: usava una chiave dell'autore originale.
- Invio degli ascolti a un servizio online (dalla 0.1.1). Gli ascolti si tengono sul telefono: vedi lo storico.
- Lyrically: chiedeva i testi di Apple Music passando da un intermediario.
- Controllo degli aggiornamenti: avrebbe proposto l'app originale.
- Varianti `github` e `playstore`, e nell'APK le lingue diverse da italiano e inglese.

I motivi di ogni scelta sono in [docs/progetto.md](docs/progetto.md).

## La cartella della radio

Un file è un **parlato** se:
- sta in una sottocartella `Parlati`, `Stacchi`, `Voci`, `DJ`, `Speech` o `Jingle`;
- oppure il suo nome comincia con `dj-`, `stacco-`, `parlato-`, `voce-` o `jingle-`;
- oppure ha genere `Speech` o `Parlato`.

Tutto il resto è un brano. Se sincronizzi la cartella con Syncthing, i file nuovi entrano da soli.

## Rete

Tutto spento all'inizio. Ogni voce dice a chi va la richiesta prima di accendersi: testi (lrclib.net, lyrics-api.boidu.dev), copertine e foto
(Deezer, MusicBrainz, Cover Art Archive), profili per cuffie (GitHub), le radio web che aggiungi. Syncthing si interroga solo
sul telefono stesso. I permessi sono spiegati in [PERMISSIONS.md](PERMISSIONS.md).

## Compilare

Serve un JDK 25 e l'SDK Android 37. `bash ./gradlew :app:assembleRelease`. La chiave di firma si legge da
`~/.config/ortix-musica/signing.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`); senza, l'APK esce non firmato.

`app/libs/taglib-1.0.6-ortix1.aar` è già nel sorgente; `utils/taglib.sh CARTELLA` lo ricrea da Kyant0/taglib 1.0.6 e TagLib 2.2.1
(servono NDK 30.0.16248370 e CMake 4.1.2).

Test: `bash ./gradlew :app:testDebugUnitTest`. Gli strumenti per le prove su emulatore sono in [prove/](prove).

## English

Ortix Musica is a fork of [BoomingMusic](https://github.com/mardous/BoomingMusic) 1.4.3 by Christians Martínez Alvarado (mardous). It adds a
radio mode that shuffles a local folder without repeats, manual web radio addresses, Syncthing status, relative-path m3u playlists, and a
confirmation before any music file is changed or deleted. No Google services, no tracking, and no network use until you turn it on. It is not
the official version: please do not report its problems to the original author.

## Licenza

[GPL-3.0](LICENSE.txt), come l'originale. Senza alcuna garanzia.

Copyright © 2025-2026 Christians Martínez Alvarado, per BoomingMusic. Le modifiche di Ortix Musica sono del 2026, con la stessa licenza.
Il codice nuovo sta in `it.ortix.musica`, quello originale in `com.mardous.booming`.

## Ortix (0.3.0, ORTIX-95)

Con Ortix 0.5.0 la schermata Syncthing mostra lo stato della cartella della musica senza chiave, e da lì si chiede di condividerla o di smettere. La conferma è in Ortix. Nessun permesso nuovo; il client (`it/ortix/centro/CentroOrtix.kt`) parla solo con un Ortix firmato con il certificato ufficiale. Icone per brano e widget usano ancora la chiave. Prove nel repo di Ortix, `docs/prove-ortix-95/`.

## Storico degli ascolti (0.4.0, ORTIX-101)

Un brano conta dopo metà della durata, al massimo 4 minuti e almeno 30 secondi di musica suonata davvero; servono artista e titolo. Parlati e
radio web no. Con la cronologia spenta nelle Impostazioni non si registra niente.

Il codice sta in `it/ortix/musica/ascolti`. Formato degli eventi, unione fra dispositivi, accesso alle cartelle e soglia vengono da
[Ortix Scrobbler](https://github.com/alanbimbati/ortix-scrobbler), fork di [Pano Scrobbler](https://github.com/kawaiiDango/pano-scrobbler) di
kawaiiDango, GPL-3.0-or-later.
