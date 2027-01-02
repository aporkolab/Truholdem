package com.truholdem.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;


import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "poker_games", indexes = {
        @Index(name = "idx_game_phase", columnList = "phase"),
        @Index(name = "idx_game_finished", columnList = "isFinished"),
        @Index(name = "idx_game_created_at", columnList = "createdAt")
})
public class Game {

    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    private UUID id;

    @Version
    private Long version;

    @Column(updatable = false)
    private Instant createdAt;

    private Instant updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = Instant.now();
        updatedAt = Instant.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    @OneToMany(mappedBy = "game", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("seatPosition ASC")
    private List<Player> players = new ArrayList<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "game_community_cards", joinColumns = @JoinColumn(name = "game_id"))
    @OrderColumn
    private List<Card> communityCards = new ArrayList<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "game_deck", joinColumns = @JoinColumn(name = "game_id"))
    @OrderColumn
    private List<Card> deck = new ArrayList<>();

    private int currentPot;

    @Enumerated(EnumType.STRING)
    private GamePhase phase;

    private int currentPlayerIndex;

    private int currentBet;

    private int smallBlind;

    private int bigBlind;

    private int dealerPosition;

    private String winnerName;

    private String winningHandDescription;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "game_winner_ids", joinColumns = @JoinColumn(name = "game_id"))
    private List<UUID> winnerIds = new ArrayList<>();

    private boolean isFinished;

    private int handNumber;

    private int lastRaiseAmount;

    private int minRaiseAmount;

    /** Who bet or raised last on this street. */
    private UUID lastAggressorId;

    /**
     * Seats of the button and the blinds. A seat can be empty after an elimination: that is a dead
     * button or a dead small blind.
     */
    private int buttonSeatPosition;
    private Integer smallBlindSeat;
    private Integer bigBlindSeat;
    private boolean deadButton;

    public Game() {
        this.smallBlind = 10;
        this.bigBlind = 20;
        this.phase = GamePhase.PRE_FLOP;
        this.dealerPosition = 0;
        this.buttonSeatPosition = 0;
        this.deadButton = false;
        this.isFinished = false;
        this.handNumber = 1;
        this.minRaiseAmount = bigBlind;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public List<Player> getPlayers() {
        return players;
    }

    public void setPlayers(List<Player> players) {
        this.players = players;
    }

    public void addPlayer(Player player) {
        players.add(player);
        player.setGame(this);
    }

    public List<Card> getCommunityCards() {
        return communityCards;
    }

    public void setCommunityCards(List<Card> communityCards) {
        this.communityCards = communityCards;
    }

    public void addCommunityCard(Card card) {
        this.communityCards.add(card);
    }

    public int getCurrentPot() {
        return currentPot;
    }

    public void setCurrentPot(int currentPot) {
        this.currentPot = currentPot;
    }

    public GamePhase getPhase() {
        return phase;
    }

    public void setPhase(GamePhase phase) {
        this.phase = phase;
    }

    public int getCurrentPlayerIndex() {
        return currentPlayerIndex;
    }

    public void setCurrentPlayerIndex(int currentPlayerIndex) {
        this.currentPlayerIndex = currentPlayerIndex;
    }

    public int getCurrentBet() {
        return currentBet;
    }

    public void setCurrentBet(int currentBet) {
        this.currentBet = currentBet;
    }

    public int getSmallBlind() {
        return smallBlind;
    }

    public void setSmallBlind(int smallBlind) {
        this.smallBlind = smallBlind;
    }

    public int getBigBlind() {
        return bigBlind;
    }

    public void setBigBlind(int bigBlind) {
        this.bigBlind = bigBlind;
    }

    public List<Card> getDeck() {
        return deck;
    }

    public void setDeck(List<Card> deck) {
        this.deck = deck;
    }

    public int getDealerPosition() {
        return dealerPosition;
    }

    public void setDealerPosition(int dealerPosition) {
        this.dealerPosition = dealerPosition;
    }

    public String getWinnerName() {
        return winnerName;
    }

    public void setWinnerName(String winnerName) {
        this.winnerName = winnerName;
    }

    public String getWinningHandDescription() {
        return winningHandDescription;
    }

    public void setWinningHandDescription(String winningHandDescription) {
        this.winningHandDescription = winningHandDescription;
    }

    public List<UUID> getWinnerIds() {
        return winnerIds;
    }

    public void setWinnerIds(List<UUID> winnerIds) {
        this.winnerIds = winnerIds;
    }

    public boolean isFinished() {
        return isFinished;
    }

    public void setFinished(boolean finished) {
        isFinished = finished;
    }

    public int getHandNumber() {
        return handNumber;
    }

    public void setHandNumber(int handNumber) {
        this.handNumber = handNumber;
    }

    public int getLastRaiseAmount() {
        return lastRaiseAmount;
    }

    public void setLastRaiseAmount(int lastRaiseAmount) {
        this.lastRaiseAmount = lastRaiseAmount;
    }

    public int getMinRaiseAmount() {
        return minRaiseAmount;
    }

    public void setMinRaiseAmount(int minRaiseAmount) {
        this.minRaiseAmount = minRaiseAmount;
    }

    public Player getCurrentPlayer() {
        if (players.isEmpty() || currentPlayerIndex < 0 || currentPlayerIndex >= players.size()) {
            return null;
        }
        return players.get(currentPlayerIndex);
    }

    /** Whether the last hand left all the chips to one player, so that no other hand can follow. */
    public boolean isOver() {
        return isFinished && players.stream().filter(p -> p.getChips() > 0).count() < 2;
    }

    public List<Player> getPlayersStillInHand() {
        return players.stream().filter(p -> !p.isFolded()).toList();
    }

    public Optional<Player> findPlayer(UUID playerId) {
        return players.stream()
                .filter(p -> p.getId().equals(playerId))
                .findFirst();
    }

    public void addToPot(int amount) {
        currentPot += amount;
    }

    /**
     * Gives the part of the highest bet that nobody matched back to the player who made it.
     */
    public void returnUncalledBet() {
        List<Player> byBet = players.stream()
                .sorted(Comparator.comparingInt(Player::getTotalBetInRound).reversed())
                .limit(2)
                .toList();
        if (byBet.size() < 2 || byBet.getFirst().isFolded()) {
            return;
        }
        int uncalled = byBet.getFirst().getTotalBetInRound() - byBet.getLast().getTotalBetInRound();
        if (uncalled > 0) {
            byBet.getFirst().takeBack(uncalled);
            currentPot -= uncalled;
        }
    }

    /**
     * The main pot and the side pots. Empty once the hand is over and the chips are paid out.
     */
    public List<Pot> getPots() {
        return Pot.split(players, currentPot);
    }

    /**
     * Whether the player may raise. A player who has already acted may not, when the all-ins since
     * then were too small to count as a raise.
     */
    public boolean isRaiseAllowed(Player player) {
        return player.canAct()
                && (!player.hasActed() || currentBet - player.getBetAmount() >= minRaiseAmount);
    }

    public void resetForNewHand() {
        this.communityCards.clear();
        this.currentPot = 0;
        this.currentBet = 0;
        this.phase = GamePhase.PRE_FLOP;
        this.winnerName = null;
        this.winningHandDescription = null;
        this.winnerIds.clear();
        this.isFinished = false;
        this.lastRaiseAmount = bigBlind;
        this.minRaiseAmount = bigBlind;
        this.lastAggressorId = null;
        this.handNumber++;

        moveButtonAndBlinds();

        for (Player player : players) {
            player.clearHand();
            player.setFolded(false);
            player.setBetAmount(0);
            player.setHasActed(false);
            player.setAllIn(false);
            player.setTotalBetInRound(0);
        }
    }

    /**
     * Puts the button on the dealer's seat and the blinds on the next ones, for the first hand.
     */
    public void placeButtonAndBlinds() {
        buttonSeatPosition = players.get(dealerPosition % players.size()).getSeatPosition();
        deadButton = false;
        smallBlindSeat = players.size() == 2 ? buttonSeatPosition : seatAfter(buttonSeatPosition);
        bigBlindSeat = seatAfter(smallBlindSeat);
    }

    /**
     * Dead button rule: the big blind moves to the next player, the small blind to the seat that had
     * the big blind and the button to the seat that had the small blind, even if that player is out.
     * Nobody skips a blind or pays one twice this way.
     */
    private void moveButtonAndBlinds() {
        if (players.isEmpty()) {
            return;
        }
        if (smallBlindSeat == null || bigBlindSeat == null) {
            smallBlindSeat = seatAfter(buttonSeatPosition);
            bigBlindSeat = seatAfter(smallBlindSeat);
        }
        int lastBigBlindSeat = bigBlindSeat;
        bigBlindSeat = seatAfter(lastBigBlindSeat);
        if (players.size() == 2) {
            // Heads-up the button is the small blind
            smallBlindSeat = seatAfter(bigBlindSeat);
            buttonSeatPosition = smallBlindSeat;
        } else {
            buttonSeatPosition = smallBlindSeat;
            smallBlindSeat = lastBigBlindSeat;
        }
        deadButton = playerAtSeat(buttonSeatPosition).isEmpty();
        dealerPosition = players.indexOf(playerAtOrBefore(buttonSeatPosition));
    }

    /** The player who posts the small blind, if that seat is not empty. */
    public Optional<Player> getSmallBlindPlayer() {
        return smallBlindSeat == null ? Optional.empty() : playerAtSeat(smallBlindSeat);
    }

    public Optional<Player> getBigBlindPlayer() {
        return bigBlindSeat == null ? Optional.empty() : playerAtSeat(bigBlindSeat);
    }

    private Optional<Player> playerAtSeat(int seat) {
        return players.stream().filter(p -> p.getSeatPosition() == seat).findFirst();
    }

    /** The next occupied seat clockwise. */
    private int seatAfter(int seat) {
        return players.stream()
                .mapToInt(Player::getSeatPosition)
                .filter(s -> s > seat)
                .min()
                .orElseGet(() -> players.stream().mapToInt(Player::getSeatPosition).min().orElse(0));
    }

    private Player playerAtOrBefore(int seat) {
        return players.stream()
                .filter(p -> p.getSeatPosition() <= seat)
                .max(Comparator.comparingInt(Player::getSeatPosition))
                .orElseGet(() -> Collections.max(players, Comparator.comparingInt(Player::getSeatPosition)));
    }

    public UUID getLastAggressorId() {
        return lastAggressorId;
    }

    public void setLastAggressorId(UUID lastAggressorId) {
        this.lastAggressorId = lastAggressorId;
    }

    public int getButtonSeatPosition() {
        return buttonSeatPosition;
    }

    public void setButtonSeatPosition(int buttonSeatPosition) {
        this.buttonSeatPosition = buttonSeatPosition;
    }

    public boolean isDeadButton() {
        return deadButton;
    }

    public void setDeadButton(boolean deadButton) {
        this.deadButton = deadButton;
    }

    /** The players who are still in the hand, clockwise from the left of the button. */
    public List<Player> getPlayersLeftOfButton() {
        return stillInHandFrom(dealerPosition + 1);
    }

    /**
     * The players who are still in the hand in the order in which they show their cards: whoever bet
     * or raised last on the final street starts, or the first player after the button.
     */
    public List<Player> getShowdownOrder() {
        return findPlayer(lastAggressorId)
                .filter(player -> !player.isFolded())
                .map(player -> stillInHandFrom(players.indexOf(player)))
                .orElseGet(this::getPlayersLeftOfButton);
    }

    private List<Player> stillInHandFrom(int index) {
        return IntStream.range(0, players.size())
                .mapToObj(step -> players.get((index + step) % players.size()))
                .filter(player -> !player.isFolded())
                .toList();
    }

    public Long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
