# Mantenere Ortix Musica

**Compilare e provare** (JDK 25, Android SDK 37.2, Gradle 9.6 dal wrapper; `JAVA_HOME` e `ANDROID_HOME` impostati):

    prove/pesante.sh bash prove/costruisci.sh

`pesante.sh` prende il blocco condiviso fra le app Ortix. Gli APK finiscono in `app/build/outputs/apk/release/`. Android minimo 7.1 (API 25, con `coreLibraryDesugaring`), destinazione API 36.
Con due Syncthing veri e temporanei: aggiungere `ORTIX_SYNCTHING=1` davanti e, in fondo, `testDebugUnitTest --tests '*RealSyncthing*'`. Le prove in emulatore sono in `prove/`, solo con musica finta.

**Firma.** La configurazione è in `~/.config/ortix-musica/signing.properties`, letta da Gradle da sola. Senza una copia di quella cartella l'app installata non si può più aggiornare.

**Dove sta il codice.** `com.mardous.booming` è BoomingMusic, con le modifiche strettamente necessarie. Il codice Ortix è in `it.ortix.musica`; testi in `ortix.xml`, icone `ortix_*`.
Componenti inclusi senza Gradle: `docs/componenti.json`. Decisioni: `docs/progetto.md`.

**Novità da BoomingMusic.** Base: tag `v1.4.3` (`a33943e7`); il ramo parte da `9c78f4f8`. Il remoto `upstream` è in sola lettura.

    git fetch upstream --tags
    git merge vNUOVA          # oppure git cherry-pick, per una sola correzione
    prove/pesante.sh bash prove/costruisci.sh

Conflitti probabili: adattatori delle liste (una riga per l'icona di stato), `HomeScreen`, `QueueScreen`, `WidgetUpdater`, colori, menu, `app/build.gradle.kts`.
Non riportare: Last.fm, Lyrically, controllo aggiornamenti, varianti `github` e `playstore`.

**Podcast.** Il codice di AntennaPod è in `antennapod/`, **senza modifiche**: per passare a una versione nuova `utils/antennapod.sh 3.14.0`, poi compilare e provare. I `build.gradle.kts` accanto sono nostri. Se cambia lo schema del database, `PodcastTest` prova ancora la migrazione; controllare anche `net/common` (usa una classe interna di OkHttp) e le interfacce riempite in `Podcasts.installHooks`. Formati e scelte: `docs/podcast.md`.

**TagLib.** `libtaglib.so` non è quella di Maven (il suo sorgente non è verificabile): `app/libs/taglib-1.0.6-ortix1.aar` si ricrea con
`prove/pesante.sh utils/taglib.sh /tmp/ortix-taglib`. Per aggiornare TagLib si cambiano i commit nello script e il nome dell'AAR.

**Dipendenze.** Solo in `gradle/libs.versions.toml`, con versione fissa. Dopo un aggiornamento di Media3, Room, Glance o Compose provare riproduzione, aggiornamento dalla versione precedente e widget.

**Punti fragili**
- Syncthing: prima della 2.2 `availability` può sbagliare, quindi niente spunta. Se cambiano `db/file`, `db/completion` o gli eventi, si rompe `SyncSource.kt`; `FakeSyncthing` nei test ne descrive le risposte.
- Android nasconde `.stfolder` e dà le date in secondi: vedi `SongJudge` e `Signals`.
- Le conferme sono in `ortix_conferme.db`, con numero di versione. Si possono perdere: si ricreano da sole.
- La coda salvata usa la posizione come chiave, non il brano: non tornare indietro unendo l'originale.
- `OldData.kt` ripulisce i dati delle versioni 0.1.x: resta finché qualcuno può aggiornare da quelle.
- Storico: il formato è di Ortix Scrobbler (`ortix/` nel suo repo). Una modifica va fatta in tutti e due, lasciando leggibili i file già scritti.
