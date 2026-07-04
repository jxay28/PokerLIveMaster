package com.pokerlivemaster.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pokerlivemaster.engine.PokerGameEngine
import com.pokerlivemaster.model.GamePhase
import com.pokerlivemaster.model.GameState
import com.pokerlivemaster.model.Player
import com.pokerlivemaster.network.NetworkUtils
import com.pokerlivemaster.server.LocalServerManager

private enum class Screen {
    HOME,
    INSTRUCTIONS,
    NEW_GAME,
    LOBBY,
    TABLE
}

@Composable
fun PokerLiveMasterApp(
    engine: PokerGameEngine,
    serverManager: LocalServerManager
) {
    val state by engine.state.collectAsState()
    var screen by remember { mutableStateOf(Screen.HOME) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state.phase) {
        if (state.phase in listOf(GamePhase.PREFLOP, GamePhase.FLOP, GamePhase.TURN, GamePhase.RIVER, GamePhase.SHOWDOWN)) {
            screen = Screen.TABLE
        }
    }

    SurfaceScaffold(message = message) {
        when (screen) {
            Screen.HOME -> HomeScreen(
                onNewGame = { screen = Screen.NEW_GAME },
                onInstructions = { screen = Screen.INSTRUCTIONS }
            )
            Screen.INSTRUCTIONS -> InstructionsScreen(onBack = { screen = Screen.HOME })
            Screen.NEW_GAME -> NewGameScreen(
                onCreate = { maxPlayers, stack, smallBlind, bigBlind, ante, duration ->
                    engine.createGame(maxPlayers, stack, smallBlind, bigBlind, ante, duration)
                    message = null
                    screen = Screen.LOBBY
                },
                onBack = { screen = Screen.HOME }
            )
            Screen.LOBBY -> LobbyScreen(
                state = state,
                port = serverManager.port,
                onStartServer = {
                    message = serverManager.start().fold(
                        onSuccess = { "Server avviato sulla porta ${serverManager.port}" },
                        onFailure = { "Server non avviato: ${it.message}" }
                    )
                },
                onStartHand = {
                    message = engine.startHand().exceptionOrNull()?.message
                },
                onTable = { screen = Screen.TABLE },
                onBack = { screen = Screen.HOME }
            )
            Screen.TABLE -> TableScreen(
                state = state,
                onNewHand = {
                    message = engine.startHand().exceptionOrNull()?.message
                },
                onAssignWinners = { winners ->
                    message = engine.assignWinners(winners).exceptionOrNull()?.message
                },
                onReset = {
                    engine.resetGame()
                    screen = Screen.LOBBY
                },
                onLobby = { screen = Screen.LOBBY }
            )
        }
    }
}

@Composable
private fun SurfaceScaffold(
    message: String?,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(18.dp)
    ) {
        content()
        if (!message.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = message,
                color = MaterialTheme.colorScheme.secondary,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun HomeScreen(
    onNewGame: () -> Unit,
    onInstructions: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Poker Live Master",
            fontSize = 34.sp,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(28.dp))
        Button(onClick = onNewGame, modifier = Modifier.fillMaxWidth()) {
            Text("Nuova partita")
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onInstructions, modifier = Modifier.fillMaxWidth()) {
            Text("Istruzioni connessione")
        }
    }
}

@Composable
private fun InstructionsScreen(onBack: () -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Header("Connessione")
            Text(
                "Attiva l'hotspot del Master, collega i giocatori alla rete Wi-Fi e poi premi Avvia server.",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
        item {
            Text("1. Crea una nuova partita.")
            Text("2. Attiva manualmente l'hotspot Android del dispositivo Master.")
            Text("3. Fai collegare i telefoni dei giocatori alla rete Wi-Fi del Master.")
            Text("4. Premi Avvia server nella lobby.")
            Text("5. Fai scansionare il QR code o aprire il link mostrato.")
        }
        item {
            Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                Text("Indietro")
            }
        }
    }
}

@Composable
private fun NewGameScreen(
    onCreate: (Int, Int, Int, Int, Int, Int) -> Unit,
    onBack: () -> Unit
) {
    var maxPlayers by remember { mutableStateOf(6) }
    var stack by remember { mutableStateOf("1000") }
    var smallBlind by remember { mutableStateOf("5") }
    var bigBlind by remember { mutableStateOf("10") }
    var ante by remember { mutableStateOf("0") }
    var duration by remember { mutableStateOf("15") }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Header("Nuova partita") }
        item {
            Text("Numero giocatori")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (2..4).forEach { count ->
                    PlayerCountButton(count, maxPlayers == count) { maxPlayers = count }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (5..6).forEach { count ->
                    PlayerCountButton(count, maxPlayers == count) { maxPlayers = count }
                }
            }
        }
        item { NumberField("Stack iniziale", stack) { stack = it } }
        item { NumberField("Piccolo buio", smallBlind) { smallBlind = it } }
        item { NumberField("Grande buio", bigBlind) { bigBlind = it } }
        item { NumberField("Ante", ante) { ante = it } }
        item { NumberField("Durata bui minuti", duration) { duration = it } }
        item {
            Button(
                onClick = {
                    onCreate(
                        maxPlayers,
                        stack.toIntOrNull() ?: 1000,
                        smallBlind.toIntOrNull() ?: 5,
                        bigBlind.toIntOrNull() ?: 10,
                        ante.toIntOrNull() ?: 0,
                        duration.toIntOrNull() ?: 15
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Crea partita")
            }
        }
        item {
            OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                Text("Indietro")
            }
        }
    }
}

@Composable
private fun LobbyScreen(
    state: GameState,
    port: Int,
    onStartServer: () -> Unit,
    onStartHand: () -> Unit,
    onTable: () -> Unit,
    onBack: () -> Unit
) {
    val addresses = remember(state.serverRunning) { NetworkUtils.localIpAddresses() }
    val ip = addresses.firstOrNull()?.hostAddress
    val url = ip?.let { "http://$it:$port/player" }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Header("Lobby")
            Text("Codice partita: ${state.gameCode.ifBlank { "non creata" }}")
            Text("Server: ${if (state.serverRunning) "attivo" else "spento"}")
        }
        item {
            InfoBox {
                Text("Attiva l'hotspot del Master, collega i giocatori alla rete Wi-Fi e poi premi Avvia server.")
            }
        }
        items(state.players) { player ->
            SeatRow(player)
        }
        item {
            Text("IP locale: ${ip ?: "non disponibile"}")
            Text("Porta server: $port")
            if (url != null) {
                Text(url, color = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.height(10.dp))
                QrCodeImage(content = url)
            }
            if (addresses.size > 1) {
                Spacer(Modifier.height(10.dp))
                Text("Se un telefono risulta disconnesso, prova uno di questi link:")
                addresses.drop(1).forEach { address ->
                    Text(
                        text = "http://${address.hostAddress}:$port/player  (${address.interfaceName})",
                        color = MaterialTheme.colorScheme.secondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        item {
            Button(onClick = onStartServer, modifier = Modifier.fillMaxWidth()) {
                Text("Avvia server")
            }
            Button(onClick = onStartHand, modifier = Modifier.fillMaxWidth()) {
                Text("Avvia mano")
            }
            OutlinedButton(onClick = onTable, modifier = Modifier.fillMaxWidth()) {
                Text("Vai al tavolo")
            }
            OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                Text("Home")
            }
        }
    }
}

@Composable
private fun TableScreen(
    state: GameState,
    onNewHand: () -> Unit,
    onAssignWinners: (Set<Int>) -> Unit,
    onReset: () -> Unit,
    onLobby: () -> Unit
) {
    var winners by remember(state.handNumber, state.phase) { mutableStateOf(emptySet<Int>()) }
    val winnerCandidates = state.players.filter { it.joined && (it.inHand || state.phase == GamePhase.SHOWDOWN) }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Header("Tavolo Master")
            Text("Fase: ${state.phase.name}")
            Text("Dealer: ${state.dealerSeat ?: "-"}  SB: ${state.smallBlindSeat ?: "-"}  BB: ${state.bigBlindSeat ?: "-"}")
            Text("Turno corrente: ${state.currentTurnSeat ?: "-"}")
            Text("Piatto: ${state.pot}")
            Text("Bui attuali: ${state.smallBlind}/${state.bigBlind}  Ante: ${state.ante}")
        }
        item {
            Text("Carte comuni")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (0 until 5).forEach { index ->
                    val card = state.communityCards.getOrNull(index)?.shortName
                    PlayingCard(text = card ?: "PLM", hidden = card == null)
                }
            }
        }
        items(state.players) { player ->
            PlayerStatusRow(player)
        }
        if (state.phase == GamePhase.SHOWDOWN) {
            item {
                Text("Assegna vincitore", fontWeight = FontWeight.Bold)
                winnerCandidates.forEach { player ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = player.seat in winners,
                            onCheckedChange = { checked ->
                                winners = if (checked) winners + player.seat else winners - player.seat
                            }
                        )
                        Text("Posto ${player.seat} - ${player.name ?: "Senza nome"}")
                    }
                }
                Button(
                    onClick = { onAssignWinners(winners) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Assegna vincitori")
                }
            }
        }
        item {
            Button(onClick = onNewHand, modifier = Modifier.fillMaxWidth()) {
                Text("Nuova mano")
            }
            OutlinedButton(onClick = onLobby, modifier = Modifier.fillMaxWidth()) {
                Text("Lobby")
            }
            OutlinedButton(onClick = onReset, modifier = Modifier.fillMaxWidth()) {
                Text("Reset partita")
            }
        }
    }
}

@Composable
private fun NumberField(label: String, value: String, onValueChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { next -> onValueChange(next.filter { it.isDigit() }.take(8)) },
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun PlayerCountButton(count: Int, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        Button(onClick = onClick, modifier = Modifier.width(58.dp)) {
            Text(count.toString())
        }
    } else {
        OutlinedButton(onClick = onClick, modifier = Modifier.width(58.dp)) {
            Text(count.toString())
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text = text,
        fontSize = 28.sp,
        fontWeight = FontWeight.Black,
        color = MaterialTheme.colorScheme.onBackground
    )
}

@Composable
private fun InfoBox(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(12.dp)
    ) {
        content()
    }
}

@Composable
private fun SeatRow(player: Player) {
    Card(
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Posto ${player.seat}", fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(12.dp))
            Text(if (player.joined) player.name.orEmpty() else "libero")
        }
    }
}

@Composable
private fun PlayerStatusRow(player: Player) {
    Card(
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Posto ${player.seat}", fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Text(player.name ?: "libero")
            }
            Text("Stack ${player.stack}  Puntata ${player.currentBet}")
            Text("Stato: ${playerStatus(player)}")
        }
    }
}

@Composable
private fun PlayingCard(text: String, hidden: Boolean) {
    Box(
        modifier = Modifier
            .size(width = 54.dp, height = 78.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (hidden) Color(0xFF1F4F84) else Color(0xFFF8F3DF))
            .border(1.dp, Color(0xAAFFFFFF), RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (hidden) Color.White else Color(0xFF101914),
            fontWeight = FontWeight.Black
        )
    }
}

private fun playerStatus(player: Player): String = when {
    !player.joined -> "libero"
    player.folded -> "fold"
    player.allIn -> "all-in"
    player.inHand -> "in mano"
    else -> "in attesa"
}
