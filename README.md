# Poker Live Master

MVP Android nativo in Kotlin per gestire una partita live di Texas Hold'em da un dispositivo Master.

## Come provarlo

1. Apri questa cartella con Android Studio.
2. Lascia sincronizzare Gradle e installare eventuali SDK mancanti.
3. Compila e installa l'app sul dispositivo Master.
4. Attiva manualmente l'hotspot del Master.
5. Crea una partita, premi `Avvia server` e fai scansionare il QR ai giocatori.

## Funzioni presenti

- UI Master in Jetpack Compose.
- Creazione partita fino a 6 giocatori.
- Lobby con IP locale, porta `8080` e QR code.
- Server HTTP locale offline basato su `ServerSocket`.
- Pagina mobile `/player` con polling su `/api/state`.
- Pagina giocatore curata per mobile con gesture sulle carte private:
  - drag verso l'alto per spizzicare;
  - doppio tap per bloccare o ricoprire;
  - controlli puntata con importo totale esatto, chip rapidi e tastierino.
- API `/api/join` e `/api/action`.
- Motore poker MVP separato dalla UI:
  - mazzo da 52 carte;
  - shuffle;
  - dealer, small blind, big blind e ante;
  - fold, check, call, raise, all-in;
  - avanzamento automatico preflop, flop, turn, river, showdown;
  - assegnazione manuale di uno o piu vincitori dal Master.

## Note MVP

Lo stato resta in memoria. Non c'e calcolo automatico del vincitore a showdown e non c'e autenticazione dei telefoni dei giocatori: e una base offline pensata per essere estesa.
