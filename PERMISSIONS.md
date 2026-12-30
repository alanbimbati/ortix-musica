# Permessi

Nessuno in più dell'originale. Ortix Musica non chiede l'accesso a tutti i file, la posizione, il microfono o i contatti.

| Permesso | A che cosa serve | Quando | Android |
|---|---|---|---|
| `READ_MEDIA_AUDIO` | Leggere la musica. Senza, l'app non ha niente da suonare | Chiesto al primo avvio | dal 13 |
| `READ_EXTERNAL_STORAGE` | Lo stesso, sulle versioni precedenti | Chiesto al primo avvio | fino al 12 |
| `WRITE_EXTERNAL_STORAGE` | Salvare playlist e modifiche ai tag | Chiesto al primo avvio | fino al 10 |
| `POST_NOTIFICATIONS` | I comandi nella notifica | Chiesto, si può rifiutare | dal 13 |
| `BLUETOOTH_CONNECT` | Riprendere la musica quando si collegano le cuffie | Chiesto, si può rifiutare | dal 12 |
| `BLUETOOTH` | Lo stesso, sulle versioni precedenti | Automatico | fino all'11 |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Suonare con lo schermo spento o da un'altra app | Automatico | tutti, il secondo dal 14 |
| `WAKE_LOCK` | Non far addormentare il telefono mentre suona | Automatico | tutti |
| `RECEIVE_BOOT_COMPLETED` | Aggiunto dalla libreria dei widget. L'app non parte da sola all'accensione | Automatico | tutti |
| `MODIFY_AUDIO_SETTINGS` | Equalizzatore ed effetti | Automatico | tutti |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Testi, copertine, radio web e podcast, solo se li attivi. Syncthing, solo sul telefono stesso | Automatico | tutti |

Android non permette di chiedere `INTERNET` all'utente: l'app tiene spento ogni uso della rete finché non lo scegli.

L'app dichiara anche i nomi dei pacchetti di Syncthing, per sapere se è installato e aprirlo, e di Ortix.

Lo storico degli ascolti non chiede permessi: la cartella la scegli tu con il selettore di Android, o la assegna Ortix con la tua conferma.

**Ascolti delle altre app** (dalla 0.6.0, spenti all’inizio): se li accendi, Android chiede l’accesso alle notifiche, che serve a vedere che cosa
stanno suonando le app che scegli. Le notifiche non vengono lette e niente va in rete; spegnendoli il servizio viene disattivato.

Per modificare o eliminare un file musicale, da Android 11 in poi, Android chiede conferma ogni volta, dopo quella dell'app.
