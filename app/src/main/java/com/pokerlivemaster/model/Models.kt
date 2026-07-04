package com.pokerlivemaster.model

import kotlin.random.Random

enum class Suit(val symbol: String) {
    CLUBS("C"),
    DIAMONDS("D"),
    HEARTS("H"),
    SPADES("S")
}

enum class Rank(val label: String) {
    TWO("2"),
    THREE("3"),
    FOUR("4"),
    FIVE("5"),
    SIX("6"),
    SEVEN("7"),
    EIGHT("8"),
    NINE("9"),
    TEN("10"),
    JACK("J"),
    QUEEN("Q"),
    KING("K"),
    ACE("A")
}

data class Card(val rank: Rank, val suit: Suit) {
    val shortName: String = "${rank.label}${suit.symbol}"
}

class Deck {
    private val cards = Suit.entries.flatMap { suit ->
        Rank.entries.map { rank -> Card(rank, suit) }
    }.shuffled(Random(System.currentTimeMillis())).toMutableList()

    fun draw(): Card = cards.removeAt(cards.lastIndex)
}

enum class GamePhase {
    WAITING,
    PREFLOP,
    FLOP,
    TURN,
    RIVER,
    SHOWDOWN,
    FINISHED
}

enum class PlayerActionType {
    FOLD,
    CHECK,
    CALL,
    RAISE,
    ALL_IN
}

data class Player(
    val seat: Int,
    val name: String? = null,
    val stack: Int = 0,
    val holeCards: List<Card> = emptyList(),
    val joined: Boolean = false,
    val inHand: Boolean = false,
    val folded: Boolean = false,
    val allIn: Boolean = false,
    val currentBet: Int = 0
)

data class GameState(
    val gameCode: String = "",
    val maxPlayers: Int = 6,
    val initialStack: Int = 1000,
    val smallBlind: Int = 5,
    val bigBlind: Int = 10,
    val ante: Int = 0,
    val levelDurationMinutes: Int = 15,
    val players: List<Player> = emptyList(),
    val phase: GamePhase = GamePhase.WAITING,
    val dealerSeat: Int? = null,
    val smallBlindSeat: Int? = null,
    val bigBlindSeat: Int? = null,
    val currentTurnSeat: Int? = null,
    val communityCards: List<Card> = emptyList(),
    val pot: Int = 0,
    val highestBet: Int = 0,
    val actedThisRound: Set<Int> = emptySet(),
    val handNumber: Int = 0,
    val serverRunning: Boolean = false
)
