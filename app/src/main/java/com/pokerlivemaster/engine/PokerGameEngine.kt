package com.pokerlivemaster.engine

import com.pokerlivemaster.model.Card
import com.pokerlivemaster.model.Deck
import com.pokerlivemaster.model.GamePhase
import com.pokerlivemaster.model.GameState
import com.pokerlivemaster.model.Player
import com.pokerlivemaster.model.PlayerActionType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

class PokerGameEngine {
    private val lock = Any()
    private var deck: Deck = Deck()
    private val _state = MutableStateFlow(GameState())

    val state: StateFlow<GameState> = _state.asStateFlow()

    fun createGame(
        maxPlayers: Int,
        initialStack: Int,
        smallBlind: Int,
        bigBlind: Int,
        ante: Int,
        levelDurationMinutes: Int
    ) = synchronized(lock) {
        val seats = (1..maxPlayers.coerceIn(2, 6)).map { seat ->
            Player(seat = seat, stack = initialStack)
        }
        _state.value = GameState(
            gameCode = generateGameCode(),
            maxPlayers = seats.size,
            initialStack = initialStack,
            smallBlind = smallBlind,
            bigBlind = bigBlind,
            ante = ante,
            levelDurationMinutes = levelDurationMinutes,
            players = seats
        )
    }

    fun setServerRunning(running: Boolean) = synchronized(lock) {
        _state.value = _state.value.copy(serverRunning = running)
    }

    fun joinPlayer(name: String, seat: Int): Result<GameState> = synchronized(lock) {
        val current = _state.value
        val player = current.players.firstOrNull { it.seat == seat }
            ?: return Result.failure(IllegalArgumentException("Posto non valido"))
        if (player.joined) return Result.failure(IllegalStateException("Posto gia occupato"))
        val updated = current.players.replaceSeat(
            seat,
            player.copy(
                name = name.trim().ifBlank { "Player $seat" },
                stack = current.initialStack,
                joined = true
            )
        )
        _state.value = current.copy(players = updated)
        Result.success(_state.value)
    }

    fun startHand(): Result<GameState> = synchronized(lock) {
        val current = _state.value
        val seated = current.players.filter { it.joined && it.stack > 0 }
        if (seated.size < 2) {
            return Result.failure(IllegalStateException("Servono almeno 2 giocatori con stack"))
        }

        deck = Deck()
        val dealer = nextSeatAfter(current.dealerSeat, seated.map { it.seat }) ?: seated.first().seat
        val smallBlindSeat = nextSeatAfter(dealer, seated.map { it.seat }) ?: dealer
        val bigBlindSeat = nextSeatAfter(smallBlindSeat, seated.map { it.seat }) ?: smallBlindSeat
        var pot = 0

        var players = current.players.map { player ->
            if (!player.joined || player.stack <= 0) {
                player.copy(
                    holeCards = emptyList(),
                    inHand = false,
                    folded = false,
                    allIn = false,
                    currentBet = 0
                )
            } else {
                val antePaid = min(player.stack, current.ante)
                pot += antePaid
                player.copy(
                    holeCards = listOf(deck.draw(), deck.draw()),
                    stack = player.stack - antePaid,
                    inHand = true,
                    folded = false,
                    allIn = player.stack - antePaid == 0,
                    currentBet = 0
                )
            }
        }

        fun postBlind(seat: Int, blind: Int) {
            val player = players.first { it.seat == seat }
            val paid = min(player.stack, blind)
            pot += paid
            players = players.replaceSeat(
                seat,
                player.copy(
                    stack = player.stack - paid,
                    currentBet = player.currentBet + paid,
                    allIn = player.stack - paid == 0
                )
            )
        }

        postBlind(smallBlindSeat, current.smallBlind)
        postBlind(bigBlindSeat, current.bigBlind)

        val firstTurn = nextActionSeatAfter(bigBlindSeat, players)
        _state.value = current.copy(
            players = players,
            phase = GamePhase.PREFLOP,
            dealerSeat = dealer,
            smallBlindSeat = smallBlindSeat,
            bigBlindSeat = bigBlindSeat,
            currentTurnSeat = firstTurn,
            communityCards = emptyList(),
            pot = pot,
            highestBet = players.maxOf { it.currentBet },
            actedThisRound = emptySet(),
            handNumber = current.handNumber + 1
        )
        maybeAdvanceAfterAction()
        Result.success(_state.value)
    }

    fun performAction(seat: Int, type: PlayerActionType, amount: Int = 0): Result<GameState> = synchronized(lock) {
        val current = _state.value
        if (current.currentTurnSeat != seat) {
            return Result.failure(IllegalStateException("Non e il turno del posto $seat"))
        }
        val player = current.players.firstOrNull { it.seat == seat && it.inHand && !it.folded }
            ?: return Result.failure(IllegalArgumentException("Giocatore non attivo"))

        var pot = current.pot
        var highestBet = current.highestBet
        var acted = current.actedThisRound + seat
        val updatedPlayer = when (type) {
            PlayerActionType.FOLD -> player.copy(folded = true)
            PlayerActionType.CHECK -> {
                if (player.currentBet != highestBet) {
                    return Result.failure(IllegalStateException("Check non disponibile"))
                }
                player
            }
            PlayerActionType.CALL -> {
                val toCall = max(0, highestBet - player.currentBet)
                val paid = pay(player, toCall)
                pot += paid.paid
                paid.player
            }
            PlayerActionType.RAISE -> {
                val minimumTarget = highestBet + current.bigBlind
                val targetBet = amount
                if (targetBet < minimumTarget && player.stack + player.currentBet > targetBet) {
                    return Result.failure(IllegalStateException("Rilancio minimo: $minimumTarget"))
                }
                val toPay = max(0, targetBet - player.currentBet)
                if (toPay <= 0) {
                    return Result.failure(IllegalStateException("Importo non valido"))
                }
                val paid = pay(player, toPay)
                val after = paid.player
                highestBet = max(highestBet, after.currentBet)
                acted = setOf(seat)
                pot += paid.paid
                after
            }
            PlayerActionType.ALL_IN -> {
                val paid = pay(player, player.stack)
                val after = paid.player
                highestBet = max(highestBet, after.currentBet)
                if (after.currentBet > current.highestBet) acted = setOf(seat)
                pot += paid.paid
                after
            }
        }

        val players = current.players.replaceSeat(seat, updatedPlayer)
        _state.value = current.copy(
            players = players,
            pot = pot,
            highestBet = highestBet,
            actedThisRound = acted,
            currentTurnSeat = nextActionSeatAfter(seat, players)
        )
        maybeAdvanceAfterAction()
        Result.success(_state.value)
    }

    fun assignWinners(winnerSeats: Set<Int>): Result<GameState> = synchronized(lock) {
        val current = _state.value
        val winners = winnerSeats
            .mapNotNull { seat -> current.players.firstOrNull { it.seat == seat && it.joined } }
            .ifEmpty { return Result.failure(IllegalArgumentException("Seleziona almeno un vincitore")) }
        val share = current.pot / winners.size
        val remainder = current.pot % winners.size
        val winnerSeatSet = winners.map { it.seat }.toSet()
        val firstWinnerSeat = winners.first().seat
        val players = current.players.map { player ->
            if (player.seat !in winnerSeatSet) {
                player.copy(inHand = false, currentBet = 0, holeCards = emptyList())
            } else {
                val extra = if (player.seat == firstWinnerSeat) remainder else 0
                player.copy(
                    stack = player.stack + share + extra,
                    inHand = false,
                    folded = false,
                    allIn = false,
                    currentBet = 0,
                    holeCards = emptyList()
                )
            }
        }
        _state.value = current.copy(
            players = players,
            phase = GamePhase.WAITING,
            currentTurnSeat = null,
            communityCards = emptyList(),
            pot = 0,
            highestBet = 0,
            actedThisRound = emptySet()
        )
        Result.success(_state.value)
    }

    fun resetGame() = synchronized(lock) {
        val current = _state.value
        _state.value = GameState(
            maxPlayers = current.maxPlayers,
            initialStack = current.initialStack,
            smallBlind = current.smallBlind,
            bigBlind = current.bigBlind,
            ante = current.ante,
            levelDurationMinutes = current.levelDurationMinutes,
            players = (1..current.maxPlayers).map { Player(seat = it, stack = current.initialStack) },
            serverRunning = current.serverRunning
        )
    }

    fun publicJson(viewerSeat: Int? = null): String = synchronized(lock) {
        stateToJson(_state.value, viewerSeat)
    }

    private fun maybeAdvanceAfterAction() {
        var current = _state.value
        val contenders = current.players.filter { it.inHand && !it.folded }
        if (contenders.size == 1 && current.phase != GamePhase.WAITING) {
            _state.value = current.copy(phase = GamePhase.SHOWDOWN, currentTurnSeat = null)
            return
        }

        while (current.phase in listOf(GamePhase.PREFLOP, GamePhase.FLOP, GamePhase.TURN, GamePhase.RIVER) &&
            bettingRoundComplete(current)
        ) {
            val resetPlayers = current.players.map { it.copy(currentBet = 0) }
            val firstTurn = firstPostFlopSeat(current.dealerSeat, resetPlayers)
            current = when (current.phase) {
                GamePhase.PREFLOP -> current.copy(
                    phase = GamePhase.FLOP,
                    communityCards = current.communityCards + listOf(deck.draw(), deck.draw(), deck.draw()),
                    players = resetPlayers,
                    highestBet = 0,
                    actedThisRound = emptySet(),
                    currentTurnSeat = firstTurn
                )
                GamePhase.FLOP -> current.copy(
                    phase = GamePhase.TURN,
                    communityCards = current.communityCards + deck.draw(),
                    players = resetPlayers,
                    highestBet = 0,
                    actedThisRound = emptySet(),
                    currentTurnSeat = firstTurn
                )
                GamePhase.TURN -> current.copy(
                    phase = GamePhase.RIVER,
                    communityCards = current.communityCards + deck.draw(),
                    players = resetPlayers,
                    highestBet = 0,
                    actedThisRound = emptySet(),
                    currentTurnSeat = firstTurn
                )
                GamePhase.RIVER -> current.copy(
                    phase = GamePhase.SHOWDOWN,
                    players = resetPlayers,
                    highestBet = 0,
                    actedThisRound = emptySet(),
                    currentTurnSeat = null
                )
                else -> current
            }
            _state.value = current
        }
    }

    private fun bettingRoundComplete(state: GameState): Boolean {
        val eligible = state.players.filter { it.inHand && !it.folded && !it.allIn }
        if (eligible.isEmpty()) return true
        return eligible.all { it.currentBet == state.highestBet && it.seat in state.actedThisRound }
    }

    private fun pay(player: Player, requested: Int): Paid {
        val paid = min(player.stack, requested)
        val newStack = player.stack - paid
        return Paid(
            player = player.copy(
                stack = newStack,
                currentBet = player.currentBet + paid,
                allIn = newStack == 0
            ),
            paid = paid
        )
    }

    private fun nextSeatAfter(currentSeat: Int?, seats: List<Int>): Int? {
        if (seats.isEmpty()) return null
        val sorted = seats.sorted()
        if (currentSeat == null) return sorted.first()
        return sorted.firstOrNull { it > currentSeat } ?: sorted.first()
    }

    private fun nextActionSeatAfter(currentSeat: Int, players: List<Player>): Int? {
        val activeSeats = players.filter { it.inHand && !it.folded && !it.allIn }.map { it.seat }
        return nextSeatAfter(currentSeat, activeSeats)
    }

    private fun firstPostFlopSeat(dealerSeat: Int?, players: List<Player>): Int? {
        val activeSeats = players.filter { it.inHand && !it.folded && !it.allIn }.map { it.seat }
        return nextSeatAfter(dealerSeat, activeSeats)
    }

    private fun List<Player>.replaceSeat(seat: Int, player: Player): List<Player> =
        map { if (it.seat == seat) player else it }

    private fun generateGameCode(): String =
        "PLM-" + String.format(Locale.US, "%04d", (1000..9999).random())

    private data class Paid(val player: Player, val paid: Int)

    private fun stateToJson(state: GameState, viewerSeat: Int?): String {
        val playersJson = state.players.joinToString(",") { player ->
            val visibleCards = if (player.seat == viewerSeat) player.holeCards else emptyList()
            """
            {
              "seat": ${player.seat},
              "name": ${json(player.name ?: "")},
              "stack": ${player.stack},
              "joined": ${player.joined},
              "inHand": ${player.inHand},
              "folded": ${player.folded},
              "allIn": ${player.allIn},
              "currentBet": ${player.currentBet},
              "holeCards": ${cardsJson(visibleCards)}
            }
            """.trimIndent()
        }
        return """
        {
          "gameCode": ${json(state.gameCode)},
          "maxPlayers": ${state.maxPlayers},
          "phase": ${json(state.phase.name)},
          "dealerSeat": ${state.dealerSeat ?: "null"},
          "smallBlindSeat": ${state.smallBlindSeat ?: "null"},
          "bigBlindSeat": ${state.bigBlindSeat ?: "null"},
          "currentTurnSeat": ${state.currentTurnSeat ?: "null"},
          "smallBlind": ${state.smallBlind},
          "bigBlind": ${state.bigBlind},
          "ante": ${state.ante},
          "levelDurationMinutes": ${state.levelDurationMinutes},
          "pot": ${state.pot},
          "highestBet": ${state.highestBet},
          "communityCards": ${cardsJson(state.communityCards)},
          "players": [$playersJson]
        }
        """.trimIndent()
    }

    private fun cardsJson(cards: List<Card>): String =
        cards.joinToString(prefix = "[", postfix = "]") { card ->
            """{"rank":${json(card.rank.label)},"suit":${json(card.suit.symbol)},"shortName":${json(card.shortName)}}"""
        }

    private fun json(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
