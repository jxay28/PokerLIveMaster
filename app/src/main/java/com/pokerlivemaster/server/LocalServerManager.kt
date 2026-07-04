package com.pokerlivemaster.server

import com.pokerlivemaster.engine.PokerGameEngine
import com.pokerlivemaster.model.PlayerActionType
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import kotlin.concurrent.thread

class LocalServerManager(
    private val engine: PokerGameEngine,
    val port: Int = 8080
) {
    @Volatile
    private var serverSocket: ServerSocket? = null

    fun isRunning(): Boolean = serverSocket != null

    fun start(): Result<Unit> {
        if (isRunning()) return Result.success(Unit)
        return runCatching {
            val socket = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress("0.0.0.0", port))
            }
            serverSocket = socket
            engine.setServerRunning(true)
            thread(name = "PokerLocalServer", isDaemon = true) {
                while (!socket.isClosed) {
                    try {
                        val client = socket.accept()
                        thread(name = "PokerLocalClient", isDaemon = true) {
                            client.use { handleClient(it.getInputStream().buffered(), it.getOutputStream()) }
                        }
                    } catch (_: Exception) {
                        if (!socket.isClosed) stop()
                    }
                }
            }
        }
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        engine.setServerRunning(false)
    }

    private fun handleClient(input: java.io.InputStream, output: OutputStream) {
        val reader = BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8))
        val requestLine = reader.readLine() ?: return
        val parts = requestLine.split(" ")
        if (parts.size < 2) return
        val method = parts[0]
        val fullPath = parts[1]
        val headers = mutableMapOf<String, String>()

        while (true) {
            val line = reader.readLine() ?: break
            if (line.isBlank()) break
            val index = line.indexOf(":")
            if (index > 0) {
                headers[line.substring(0, index).trim().lowercase()] = line.substring(index + 1).trim()
            }
        }

        val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
        val body = if (contentLength > 0) {
            CharArray(contentLength).also { reader.read(it) }.concatToString()
        } else {
            ""
        }

        val path = fullPath.substringBefore("?")
        val query = parseParams(fullPath.substringAfter("?", ""))
        val form = parseParams(body)

        val response = when {
            method == "GET" && path == "/" -> html(welcomeHtml())
            method == "GET" && path == "/player" -> html(playerHtml())
            method == "GET" && path == "/api/state" -> json(engine.publicJson(query["seat"]?.toIntOrNull()))
            method == "POST" && path == "/api/join" -> join(form)
            method == "POST" && path == "/api/action" -> action(form)
            else -> text("Not found", 404)
        }
        output.write(response.toByteArray(StandardCharsets.UTF_8))
        output.flush()
    }

    private fun join(form: Map<String, String>): String {
        val name = form["name"].orEmpty()
        val seat = form["seat"]?.toIntOrNull() ?: return json("""{"ok":false,"error":"Posto mancante"}""", 400)
        return engine.joinPlayer(name, seat)
            .fold(
                onSuccess = { json("""{"ok":true,"seat":$seat}""") },
                onFailure = { json("""{"ok":false,"error":${quote(it.message ?: "Errore")}}""", 400) }
            )
    }

    private fun action(form: Map<String, String>): String {
        val seat = form["seat"]?.toIntOrNull() ?: return json("""{"ok":false,"error":"Posto mancante"}""", 400)
        val type = when (form["type"]?.uppercase()) {
            "FOLD" -> PlayerActionType.FOLD
            "CHECK" -> PlayerActionType.CHECK
            "CALL" -> PlayerActionType.CALL
            "RAISE" -> PlayerActionType.RAISE
            "ALL_IN", "ALL-IN", "ALLIN" -> PlayerActionType.ALL_IN
            else -> return json("""{"ok":false,"error":"Azione non valida"}""", 400)
        }
        val amount = form["amount"]?.toIntOrNull() ?: 0
        return engine.performAction(seat, type, amount)
            .fold(
                onSuccess = { json("""{"ok":true}""") },
                onFailure = { json("""{"ok":false,"error":${quote(it.message ?: "Errore")}}""", 400) }
            )
    }

    private fun html(body: String, status: Int = 200): String = response(status, "text/html; charset=utf-8", body)
    private fun json(body: String, status: Int = 200): String = response(status, "application/json; charset=utf-8", body)
    private fun text(body: String, status: Int = 200): String = response(status, "text/plain; charset=utf-8", body)

    private fun response(status: Int, contentType: String, body: String): String {
        val label = if (status == 200) "OK" else "Error"
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        return "HTTP/1.1 $status $label\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n" +
            body
    }

    private fun parseParams(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return raw.split("&").mapNotNull { part ->
            val key = part.substringBefore("=", "")
            if (key.isBlank()) return@mapNotNull null
            val value = part.substringAfter("=", "")
            decode(key) to decode(value)
        }.toMap()
    }

    private fun decode(value: String): String =
        URLDecoder.decode(value, StandardCharsets.UTF_8.name())

    private fun quote(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun welcomeHtml(): String = """
        <!doctype html>
        <html lang="it">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width, initial-scale=1">
          <title>Poker Live Master</title>
          <style>
            body{margin:0;font-family:system-ui;background:#062d22;color:#f4f6ef;display:grid;min-height:100vh;place-items:center}
            main{max-width:520px;padding:28px;text-align:center}
            a{color:#f6d36b;font-size:1.2rem}
          </style>
        </head>
        <body><main><h1>Poker Live Master</h1><p>Server locale attivo.</p><p><a href="/player">Apri pagina giocatore</a></p></main></body>
        </html>
    """.trimIndent()

    private fun playerHtml(): String = """
        <!doctype html>
        <html lang="it">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover, user-scalable=no">
          <title>Poker Live Master - Player</title>
          <style>
            :root{
              color-scheme:dark;
              --felt:#062d22;
              --felt-2:#0b3c2d;
              --felt-3:#15543f;
              --gold:#d9b84f;
              --gold-2:#f3da88;
              --ink:#f8f3df;
              --muted:#b8d0c4;
              --danger:#d86262;
              --card:#fff9eb;
            }
            *{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
            html,body{min-height:100%;overscroll-behavior:none}
            body{
              margin:0;
              font-family:Inter,ui-sans-serif,system-ui,-apple-system,Segoe UI,sans-serif;
              background:
                radial-gradient(120% 70% at 50% -10%, #1d6b51 0%, transparent 55%),
                linear-gradient(145deg,#031a15 0%,#062d22 42%,#041c16 100%);
              color:var(--ink);
              touch-action:manipulation;
            }
            main{width:min(680px,100%);margin:0 auto;padding:16px 14px max(22px,env(safe-area-inset-bottom))}
            h1{margin:0;font-size:.58rem;letter-spacing:.04em;text-transform:uppercase;color:var(--gold-2);white-space:nowrap}
            h2{margin:0 0 12px;font-size:1rem}
            .topbar{display:flex;align-items:center;justify-content:space-between;gap:12px;margin:4px 0 14px}
            .brand-line{display:flex;align-items:center;gap:7px;min-width:0}
            .header-player{font-size:.86rem;font-weight:850;color:var(--ink);white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
            .seat-badge{display:inline-grid;place-items:center;min-width:34px;height:26px;margin-left:7px;border-radius:999px;background:#d9b84f;color:#13251f;font-size:.78rem;font-weight:950}
            .phase-pill{border:1px solid #ffffff24;border-radius:999px;padding:7px 11px;color:var(--muted);font-size:.78rem;background:#ffffff0d}
            .panel{
              background:linear-gradient(180deg,#0c3b2e 0%,#082b22 100%);
              border:1px solid #ffffff1f;
              border-radius:8px;
              padding:14px;
              margin:12px 0;
              box-shadow:0 14px 32px #0006,inset 0 1px 0 #ffffff14;
            }
            .hero-panel{padding:18px}
            label{display:block;margin:12px 0 7px;color:var(--muted);font-size:.86rem}
            input,select,button{font:inherit}
            input,select{
              width:100%;
              min-height:48px;
              border-radius:8px;
              border:1px solid #ffffff24;
              padding:12px;
              background:#fff8e8;
              color:#10251e;
              outline:none;
            }
            input:focus,select:focus{box-shadow:0 0 0 3px #d9b84f44;border-color:var(--gold)}
            button{
              min-height:46px;
              border:0;
              border-radius:8px;
              padding:10px 12px;
              background:linear-gradient(180deg,var(--gold-2),var(--gold));
              color:#13251f;
              font-weight:800;
              box-shadow:0 8px 18px #0005;
              transform:translateY(0);
              transition:transform .14s ease,opacity .14s ease,filter .14s ease;
            }
            button:active{transform:translateY(1px) scale(.99)}
            button:disabled{opacity:.38;filter:saturate(.55);box-shadow:none}
            .ghost{background:#ffffff10;color:var(--ink);border:1px solid #ffffff25;box-shadow:none}
            .danger{background:linear-gradient(180deg,#f08b8b,#c84f4f);color:#270f0f}
            .grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:9px}
            .triple{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:8px}
            .stats{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:8px;margin:8px 0 10px}
            .stat{background:#021b1580;border:1px solid #ffffff14;border-radius:8px;padding:10px}
            .stat span{display:block;color:var(--muted);font-size:.7rem;text-transform:uppercase}
            .stat strong{display:block;margin-top:3px;font-size:1.08rem}
            .muted{color:var(--muted)}
            .error{min-height:22px;color:#ffd1d1}
            .board{
              display:grid;
              grid-template-columns:repeat(5, minmax(44px,1fr));
              gap:8px;
              margin-top:10px;
            }
            .board-toggle{
              width:100%;
              display:flex;
              align-items:center;
              justify-content:space-between;
              background:#ffffff10;
              color:var(--ink);
              border:1px solid #ffffff25;
              box-shadow:none;
            }
            .chevron{font-size:1.15rem;transition:transform .2s ease}
            .board-panel{
              max-height:0;
              overflow:hidden;
              opacity:0;
              transform:translateY(-8px);
              transition:max-height .28s ease,opacity .22s ease,transform .22s ease;
            }
            .board-panel.open{
              max-height:170px;
              opacity:1;
              transform:translateY(0);
            }
            .board-panel.open + .board-space-note{display:none}
            .board-space-note{margin:10px 0 0;color:var(--muted);font-size:.8rem;text-align:center}
            .stats-panel{
              max-height:0;
              overflow:hidden;
              opacity:0;
              transform:translateY(-8px);
              transition:max-height .28s ease,opacity .22s ease,transform .22s ease;
            }
            .stats-panel.open{
              max-height:120px;
              opacity:1;
              transform:translateY(0);
            }
            .stats-panel.open + .stats-space-note{display:none}
            .stats-space-note{margin:10px 0 0;color:var(--muted);font-size:.8rem;text-align:center}
            .board-card,.placeholder-card{
              aspect-ratio:2.5/3.5;
              min-height:70px;
              border-radius:8px;
              display:grid;
              place-items:center;
              font-weight:950;
              letter-spacing:.02em;
              box-shadow:0 10px 18px #0007;
            }
            .board-card{background:var(--card);color:#111}
            .placeholder-card{
              background:repeating-linear-gradient(135deg,#173a88 0 8px,#102f70 8px 16px);
              color:#ffffff7a;
              border:1px solid #ffffff18;
            }
            .pocket-stage{
              position:relative;
              display:flex;
              justify-content:center;
              gap:16px;
              padding:10px 0 4px;
              perspective:900px;
            }
            .pocket-card{
              --peek:0;
              --tilt:0deg;
              position:relative;
              width:clamp(118px,39vw,170px);
              aspect-ratio:2.5/3.5;
              border-radius:10px;
              overflow:hidden;
              user-select:none;
              touch-action:none;
              transform:rotateZ(var(--tilt)) translateY(calc(var(--peek) * -5px));
              transition:transform .2s ease,filter .2s ease;
              filter:drop-shadow(0 18px 24px #0009);
            }
            .pocket-card.peeking{transition:none;filter:drop-shadow(0 24px 30px #000b)}
            .pocket-card.locked{--peek:1}
            .private-front,.private-cover{
              position:absolute;
              inset:0;
              border-radius:10px;
              display:grid;
              place-items:center;
              backface-visibility:hidden;
            }
            .private-front{
              background:linear-gradient(145deg,#fffdf4,#eadfca);
              color:#101914;
              font-size:2rem;
              font-weight:1000;
              border:1px solid #ffffff;
            }
            .private-front.red{color:#a51f36}
            .private-cover{
              background:
                linear-gradient(135deg,#ffffff18 0 1px,transparent 1px 12px),
                radial-gradient(circle at 30% 25%,#e35268 0 10%,transparent 11%),
                linear-gradient(135deg,#173a88,#0d2b69 52%,#b72f46);
              color:#fff8;
              font-size:1rem;
              font-weight:900;
              border:1px solid #ffffff30;
              transform:
                translate(calc(var(--peek) * 58px), calc(var(--peek) * -62px))
                rotate(calc(var(--peek) * 10deg));
              transition:transform .24s cubic-bezier(.2,.8,.2,1);
              box-shadow:-10px 12px 18px #0008;
            }
            .pocket-card.peeking .private-cover{transition:none}
            .corner{
              position:absolute;
              left:10px;
              top:8px;
              display:flex;
              flex-direction:column;
              align-items:center;
              line-height:.9;
              font-size:1.15rem;
            }
            .pip{font-size:2.7rem}
            .peek-hint{text-align:center;color:var(--muted);font-size:.78rem;margin:5px 0 0}
            .amount-panel{display:grid;gap:10px}
            .amount-readout{
              display:grid;
              grid-template-columns:1fr auto;
              align-items:center;
              gap:10px;
              background:#021b1580;
              border:1px solid #ffffff16;
              border-radius:8px;
              padding:10px;
            }
            .amount-readout span{color:var(--muted);font-size:.74rem;text-transform:uppercase}
            .amount-readout strong{font-size:1.55rem;color:var(--gold-2)}
            .chip-row{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:7px}
            .chip{
              min-height:38px;
              border-radius:999px;
              background:#fff8e8;
              color:#10251e;
              box-shadow:inset 0 0 0 4px #b92842,inset 0 0 0 7px #fff8e8,0 8px 14px #0005;
              font-size:.86rem;
            }
            .keypad{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:7px}
            .keypad button{background:#ffffff12;color:var(--ink);border:1px solid #ffffff1f;box-shadow:none}
            .actions{display:grid;grid-template-columns:1fr 1fr;gap:9px}
            .actions button{width:100%}
            .primary-action{grid-column:span 2}
            .seat-note{margin-top:10px;font-size:.82rem;color:var(--muted)}
            @media (max-width:380px){
              main{padding-left:10px;padding-right:10px}
              .pocket-stage{gap:10px}
              .stats{grid-template-columns:1fr 1fr}
              .stat:last-child{grid-column:span 2}
            }
          </style>
        </head>
        <body>
        <main>
          <div class="topbar">
            <div class="brand-line">
              <h1>Poker Live Master</h1>
              <div class="header-player" id="headerPlayer">- giocatore <span class="seat-badge">P -</span></div>
            </div>
            <div class="phase-pill" id="phasePill">OFFLINE</div>
          </div>

          <section id="join" class="panel hero-panel">
            <h2>Entra al tavolo</h2>
            <label for="name">Nome giocatore</label>
            <input id="name" autocomplete="name" placeholder="Il tuo nome">
            <label for="seat">Posto libero</label>
            <select id="seat"></select>
            <button onclick="joinGame()">Entra</button>
            <p id="joinError" class="error"></p>
            <p class="seat-note">Dopo l'ingresso le carte private restano visibili solo da questo telefono.</p>
          </section>

          <section id="game" style="display:none">
            <section class="panel">
              <button class="board-toggle" onclick="toggleStats()">
                <span id="statsToggleText">Mostra dettagli</span>
                <span class="chevron" id="statsChevron">⌄</span>
              </button>
              <div class="stats-panel" id="statsPanel">
                <div class="stats">
                  <div class="stat"><span>Stack</span><strong id="stack">0</strong></div>
                  <div class="stat"><span>Piatto</span><strong id="pot">0</strong></div>
                  <div class="stat"><span>Bui</span><strong id="blinds">0/0</strong></div>
                </div>
              </div>
              <p class="stats-space-note" id="statsHint">Dettagli nascosti</p>
            </section>

            <section class="panel">
              <button class="board-toggle" onclick="toggleBoard()">
                <span id="boardToggleText">Mostra board</span>
                <span class="chevron" id="boardChevron">⌄</span>
              </button>
              <div class="board-panel" id="boardPanel">
                <div class="board" id="board"></div>
              </div>
              <p class="board-space-note" id="boardHint">Board nascosta</p>
            </section>

            <section class="panel">
              <h2 id="playerTitle">Le tue carte</h2>
              <div class="pocket-stage" id="cards"></div>
              <p class="peek-hint">Trascina l'angolo verso l'alto per spizzicare. Doppio tap per bloccare/scoprire.</p>
            </section>

            <section class="panel amount-panel">
              <h2>Puntata</h2>
              <div class="amount-readout">
                <div>
                  <span>Puntata totale</span>
                  <strong id="amountDisplay">0</strong>
                </div>
                <button class="ghost" onclick="clearAmount()">C</button>
              </div>
              <input id="raiseAmount" type="number" inputmode="numeric" value="0" min="0" oninput="syncAmountFromInput()">
              <div class="chip-row">
                <button class="chip" onclick="setMinRaise()">Min</button>
                <button class="chip" onclick="addAmount(10)">+10</button>
                <button class="chip" onclick="addAmount(25)">+25</button>
                <button class="chip" onclick="addAmount(50)">+50</button>
                <button class="chip" onclick="addAmount(100)">+100</button>
                <button class="chip" onclick="setPot()">Pot</button>
                <button class="chip" onclick="setStackTarget()">Stack</button>
                <button class="chip" onclick="setCallTarget()">Call</button>
              </div>
              <div class="keypad">
                <button onclick="pressDigit('1')">1</button>
                <button onclick="pressDigit('2')">2</button>
                <button onclick="pressDigit('3')">3</button>
                <button onclick="pressDigit('4')">4</button>
                <button onclick="pressDigit('5')">5</button>
                <button onclick="pressDigit('6')">6</button>
                <button onclick="pressDigit('7')">7</button>
                <button onclick="pressDigit('8')">8</button>
                <button onclick="pressDigit('9')">9</button>
                <button onclick="backspaceAmount()">⌫</button>
                <button onclick="pressDigit('0')">0</button>
                <button onclick="sendAction('RAISE')" data-action="RAISE">OK</button>
              </div>
            </section>

            <section class="panel">
              <div class="actions">
                <button class="danger" data-action="FOLD" onclick="sendAction('FOLD')">Fold</button>
                <button class="ghost" data-action="CHECK" onclick="sendAction('CHECK')">Check</button>
                <button data-action="CALL" onclick="sendAction('CALL')">Call</button>
                <button data-action="ALL_IN" onclick="sendAction('ALL_IN')">All-in</button>
              </div>
              <p id="actionError" class="error"></p>
            </section>
          </section>
        </main>
        <script>
          let mySeat = Number(localStorage.getItem('plmSeat') || 0);
          let myName = localStorage.getItem('plmName') || '';
          let currentState = null;
          let currentMe = null;
          let activePeek = null;
          let boardOpen = false;
          let statsOpen = false;
          let missedPolls = 0;
          const lockedCards = new Set();

          async function loadState(){
            const controller = new AbortController();
            const timeout = setTimeout(function(){ controller.abort(); }, 2800);
            try{
              const url = '/api/state' + (mySeat ? '?seat=' + mySeat : '');
              const res = await fetch(url, {cache:'no-store', signal:controller.signal});
              if (!res.ok) throw new Error('HTTP ' + res.status);
              const state = await res.json();
              missedPolls = 0;
              currentState = state;
              render(state);
            }catch(e){
              missedPolls += 1;
              document.getElementById('phasePill').textContent = missedPolls >= 3 ? 'DISCONNESSO' : 'RICONNESSIONE';
            }finally{
              clearTimeout(timeout);
            }
          }

          function render(state){
            document.getElementById('phasePill').textContent = state.phase || 'LOBBY';
            renderSeats(state);
            const me = state.players.find(function(p){ return p.seat === mySeat; });
            currentMe = me || null;
            renderHeader(me);
            if (!me || !me.joined) return;

            document.getElementById('join').style.display = 'none';
            document.getElementById('game').style.display = '';
            document.getElementById('playerTitle').textContent = me.name + ' · posto ' + me.seat;
            document.getElementById('stack').textContent = me.stack;
            document.getElementById('pot').textContent = state.pot;
            document.getElementById('blinds').textContent = state.smallBlind + '/' + state.bigBlind;
            applyStatsState();
            renderBoard(state.communityCards || []);
            if (activePeek === null) renderPocket(me.holeCards || []);
            renderBetting(state, me);
          }

          function renderHeader(me){
            const header = document.getElementById('headerPlayer');
            if (!me || !me.joined) {
              header.innerHTML = '- giocatore <span class="seat-badge">P -</span>';
              return;
            }
            header.innerHTML = '- ' + escapeHtml(me.name || 'giocatore') + ' <span class="seat-badge">P ' + me.seat + '</span>';
          }

          function renderSeats(state){
            const seatSelect = document.getElementById('seat');
            if (!seatSelect) return;
            const freeSeats = state.players.filter(function(p){ return !p.joined; });
            seatSelect.innerHTML = freeSeats.map(function(p){
              return '<option value="' + p.seat + '">Posto ' + p.seat + '</option>';
            }).join('');
          }

          function renderBoard(cards){
            const slots = [];
            for (let i = 0; i < 5; i++){
              const card = cards[i];
              slots.push(card ? boardCardHtml(card) : '<div class="placeholder-card">PLM</div>');
            }
            document.getElementById('board').innerHTML = slots.join('');
            applyBoardState();
          }

          function toggleStats(){
            statsOpen = !statsOpen;
            applyStatsState();
          }

          function applyStatsState(){
            const panel = document.getElementById('statsPanel');
            const text = document.getElementById('statsToggleText');
            const chevron = document.getElementById('statsChevron');
            const hint = document.getElementById('statsHint');
            panel.classList.toggle('open', statsOpen);
            text.textContent = statsOpen ? 'Nascondi dettagli' : 'Mostra dettagli';
            chevron.style.transform = statsOpen ? 'rotate(180deg)' : 'rotate(0deg)';
            hint.style.display = statsOpen ? 'none' : '';
          }

          function toggleBoard(){
            boardOpen = !boardOpen;
            applyBoardState();
          }

          function applyBoardState(){
            const panel = document.getElementById('boardPanel');
            const text = document.getElementById('boardToggleText');
            const chevron = document.getElementById('boardChevron');
            const hint = document.getElementById('boardHint');
            panel.classList.toggle('open', boardOpen);
            text.textContent = boardOpen ? 'Nascondi board' : 'Mostra board';
            chevron.style.transform = boardOpen ? 'rotate(180deg)' : 'rotate(0deg)';
            hint.style.display = boardOpen ? 'none' : '';
          }

          function boardCardHtml(card){
            return '<div class="board-card">' + escapeHtml(card.shortName) + '</div>';
          }

          function renderPocket(cards){
            const holder = document.getElementById('cards');
            holder.innerHTML = cards.map(function(card,index){
              const locked = lockedCards.has(index);
              const color = card.suit === 'H' || card.suit === 'D' ? ' red' : '';
              return '<div class="pocket-card' + (locked ? ' locked' : '') + '" data-index="' + index + '" style="--peek:' + (locked ? 1 : 0) + ';--tilt:0deg">' +
                '<div class="private-front' + color + '">' +
                  '<div class="corner"><strong>' + escapeHtml(card.rank) + '</strong><span>' + escapeHtml(card.suit) + '</span></div>' +
                  '<div class="pip">' + suitGlyph(card.suit) + '</div>' +
                '</div>' +
                '<div class="private-cover">PLM</div>' +
              '</div>';
            }).join('');
            holder.querySelectorAll('.pocket-card').forEach(attachPeekGesture);
          }

          function attachPeekGesture(cardEl){
            cardEl.addEventListener('pointerdown', function(ev){
              ev.preventDefault();
              const index = Number(cardEl.dataset.index);
              activePeek = {
                index:index,
                element:cardEl,
                startX:ev.clientX,
                startY:ev.clientY,
                lastPeek:lockedCards.has(index) ? 1 : 0,
                moved:false
              };
              cardEl.classList.add('peeking');
              cardEl.setPointerCapture(ev.pointerId);
            });
            cardEl.addEventListener('pointermove', function(ev){
              if (!activePeek || activePeek.element !== cardEl) return;
              const dx = ev.clientX - activePeek.startX;
              const dy = activePeek.startY - ev.clientY;
              const distance = Math.max(0, dx * .65 + dy);
              const peek = clamp(distance / 118, 0, 1);
              activePeek.moved = activePeek.moved || peek > .08;
              activePeek.lastPeek = peek;
              cardEl.style.setProperty('--peek', String(peek));
              cardEl.style.setProperty('--tilt', ((dx / 18) - (dy / 34)).toFixed(2) + 'deg');
            });
            cardEl.addEventListener('pointerup', finishPeek);
            cardEl.addEventListener('pointercancel', finishPeek);
            cardEl.addEventListener('dblclick', function(ev){
              ev.preventDefault();
              toggleLock(Number(cardEl.dataset.index));
            });
          }

          function finishPeek(ev){
            if (!activePeek) return;
            const gesture = activePeek;
            const cardEl = gesture.element;
            cardEl.classList.remove('peeking');
            if (gesture.lastPeek > .72) lockedCards.add(gesture.index);
            else if (!gesture.moved) toggleLock(gesture.index);
            else lockedCards.delete(gesture.index);
            activePeek = null;
            renderPocket((currentMe && currentMe.holeCards) || []);
          }

          function toggleLock(index){
            if (lockedCards.has(index)) lockedCards.delete(index);
            else lockedCards.add(index);
            renderPocket((currentMe && currentMe.holeCards) || []);
          }

          function renderBetting(state, me){
            const active = state.currentTurnSeat === mySeat && me.inHand && !me.folded;
            document.querySelectorAll('[data-action]').forEach(function(btn){ btn.disabled = !active; });
            const toCall = Math.max(0, (state.highestBet || 0) - (me.currentBet || 0));
            const input = document.getElementById('raiseAmount');
            if (!input.dataset.touched || input.value === '0') {
              input.value = String(Math.min(me.currentBet + me.stack, Math.max(state.highestBet + state.bigBlind, me.currentBet + toCall)));
            }
            updateAmountDisplay();
          }

          function setAmount(value){
            const maxTarget = currentMe ? currentMe.currentBet + currentMe.stack : value;
            const amount = Math.max(0, Math.min(Number(value) || 0, maxTarget));
            const input = document.getElementById('raiseAmount');
            input.dataset.touched = '1';
            input.value = String(amount);
            updateAmountDisplay();
          }

          function updateAmountDisplay(){
            document.getElementById('amountDisplay').textContent = document.getElementById('raiseAmount').value || '0';
          }

          function syncAmountFromInput(){ document.getElementById('raiseAmount').dataset.touched = '1'; updateAmountDisplay(); }
          function clearAmount(){ setAmount(0); }
          function addAmount(delta){ setAmount(Number(document.getElementById('raiseAmount').value || 0) + delta); }
          function pressDigit(digit){
            const input = document.getElementById('raiseAmount');
            const next = (input.value === '0' ? '' : input.value) + digit;
            setAmount(Number(next));
          }
          function backspaceAmount(){
            const input = document.getElementById('raiseAmount');
            setAmount(Number(input.value.slice(0,-1) || 0));
          }
          function setMinRaise(){
            if (!currentState || !currentMe) return;
            setAmount((currentState.highestBet || 0) + currentState.bigBlind);
          }
          function setPot(){
            if (!currentState || !currentMe) return;
            setAmount((currentState.highestBet || 0) + currentState.pot);
          }
          function setStackTarget(){
            if (!currentMe) return;
            setAmount(currentMe.currentBet + currentMe.stack);
          }
          function setCallTarget(){
            if (!currentState || !currentMe) return;
            setAmount(Math.max(currentState.highestBet || 0, currentMe.currentBet || 0));
          }

          async function joinGame(){
            const name = document.getElementById('name').value.trim();
            const seat = document.getElementById('seat').value;
            const body = new URLSearchParams({name:name, seat:seat});
            const res = await fetch('/api/join', {method:'POST', body:body});
            const data = await res.json();
            if(data.ok){
              mySeat = Number(seat);
              myName = name;
              localStorage.setItem('plmSeat', String(mySeat));
              localStorage.setItem('plmName', myName);
              document.getElementById('joinError').textContent = '';
              loadState();
            } else {
              document.getElementById('joinError').textContent = data.error;
            }
          }

          async function sendAction(type){
            const amount = document.getElementById('raiseAmount').value || '0';
            const body = new URLSearchParams({seat:String(mySeat), type:type, amount:amount});
            const res = await fetch('/api/action', {method:'POST', body:body});
            const data = await res.json();
            document.getElementById('actionError').textContent = data.ok ? '' : data.error;
            if (data.ok) document.getElementById('raiseAmount').dataset.touched = '';
            loadState();
          }

          function suitGlyph(suit){
            if (suit === 'H') return '♥';
            if (suit === 'D') return '♦';
            if (suit === 'S') return '♠';
            return '♣';
          }
          function escapeHtml(value){
            return String(value).replace(/[&<>"']/g,function(ch){
              return {'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[ch];
            });
          }
          function clamp(value,min,max){ return Math.min(max,Math.max(min,value)); }

          loadState();
          setInterval(loadState, 1000);
        </script>
        </body>
        </html>
    """.trimIndent()
}
