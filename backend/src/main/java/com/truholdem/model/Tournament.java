package com.truholdem.model;

import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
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
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

@Entity
@Table(name = "tournaments", indexes = {
    @Index(name = "idx_tournament_status", columnList = "status"),
    @Index(name = "idx_tournament_type", columnList = "tournamentType"),
    @Index(name = "idx_tournament_start", columnList = "startTime")
})
public class Tournament {

    private static final int MAX_PLAYERS_PER_TABLE = 9;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Version
    private Long version;

    @Column(nullable = false)
    private String name;

    private UUID organizerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TournamentType tournamentType = TournamentType.FREEZEOUT;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TournamentStatus status = TournamentStatus.REGISTERING;

    @Embedded
    private BlindStructure blindStructure;

    @OneToMany(mappedBy = "tournament", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("tableNumber ASC")
    private List<TournamentTable> tables = new ArrayList<>();

    @OneToMany(mappedBy = "tournament", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("registeredAt ASC")
    private List<TournamentRegistration> registrations = new ArrayList<>();

    private int startingChips = 1500;
    private int minPlayers = 2;
    private int maxPlayers = 9;
    private int currentLevel = 1;

    private int buyIn = 100;
    private int rebuyAmount = 0;
    private int rebuyDeadlineLevel = 0;
    private int maxRebuys = 0;
    private int addOnAmount = 0;
    private int bountyAmount = 0;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "tournament_payout_structure",
        joinColumns = @JoinColumn(name = "tournament_id")
    )
    @OrderColumn(name = "position_order")
    @Column(name = "percentage")
    private List<Integer> payoutStructure = new ArrayList<>();

    private Instant levelStartTime;
    private Instant pausedAt;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant startTime;
    private Instant endTime;

    protected Tournament() {
        this.createdAt = Instant.now();
        this.blindStructure = BlindStructure.standard();
        initializeDefaultPayoutStructure();
    }

    public Tournament(String name, TournamentType type) {
        this();
        this.name = Objects.requireNonNull(name, "Tournament name cannot be null");
        this.tournamentType = Objects.requireNonNull(type, "Tournament type cannot be null");
        configureForType(type);
    }

    
    public static TournamentBuilder builder(String name) {
        return new TournamentBuilder(name);
    }

    private void configureForType(TournamentType type) {
        switch (type) {
            case REBUY -> {
                this.rebuyDeadlineLevel = 6;
                this.maxRebuys = 3;
            }
            case SIT_AND_GO -> {
                this.maxPlayers = 9;
                this.blindStructure = BlindStructure.turbo();
            }
            case MULTI_TABLE -> this.maxPlayers = 100;
            case FREEZEOUT, BOUNTY -> {
                // as the field defaults
            }
        }
        setPricesForType();
    }

    private void setPricesForType() {
        if (tournamentType == TournamentType.REBUY) {
            this.rebuyAmount = buyIn;
            this.addOnAmount = buyIn * 2;
        } else if (tournamentType == TournamentType.BOUNTY) {
            this.bountyAmount = buyIn / 2;
        }
    }

    private void initializeDefaultPayoutStructure() {

        this.payoutStructure = new ArrayList<>(List.of(50, 30, 20));
    }

    public void start() {
        validateCanStart();

        this.status = TournamentStatus.RUNNING;
        this.startTime = Instant.now();
        this.levelStartTime = startTime;
        this.currentLevel = 1;
        registrations.forEach(registration -> {
            registration.setChips(startingChips);
            registration.startPlaying();
        });
        seatPlayersRandomly();
    }

    private void validateCanStart() {
        if (status != TournamentStatus.REGISTERING) {
            throw new IllegalStateException("Tournament not in REGISTERING status");
        }
        if (registrations.size() < minPlayers) {
            throw new IllegalStateException(
                String.format("Not enough players: %d registered, %d required", 
                              registrations.size(), minPlayers));
        }
    }

    private void seatPlayersRandomly() {
        List<TournamentRegistration> players = new ArrayList<>(registrations);
        Collections.shuffle(players);

        int tableCount = Math.ceilDiv(players.size(), MAX_PLAYERS_PER_TABLE);
        for (int i = 0; i < tableCount; i++) {
            tables.add(new TournamentTable(this, i + 1));
        }
        for (int i = 0; i < players.size(); i++) {
            tables.get(i % tableCount).seatPlayer(players.get(i).getPlayerId());
        }
    }

    public void advanceLevel() {
        if (!status.isPlayable()) {
            throw new IllegalStateException("Tournament not in playable state");
        }
        this.currentLevel++;
        this.levelStartTime = Instant.now();
    }

    public BlindLevel getCurrentBlindLevel() {
        return blindStructure.getLevelAt(currentLevel);
    }

    public boolean shouldAdvanceLevel() {
        return status.isPlayable()
                && blindStructure.hasMoreLevels(currentLevel)
                && getTimeToNextLevel().isZero();
    }

    /** Zero before the start and after the end. The clock stands still during a break. */
    public Duration getTimeToNextLevel() {
        if (levelStartTime == null || status.isTerminal()) {
            return Duration.ZERO;
        }
        Instant now = pausedAt == null ? Instant.now() : pausedAt;
        Duration remaining = Duration.ofMinutes(blindStructure.getLevelDurationMinutes())
                .minus(Duration.between(levelStartTime, now));
        return remaining.isNegative() ? Duration.ZERO : remaining;
    }

    public void pause() {
        if (!status.isPlayable()) {
            throw new IllegalStateException("Tournament is not in a playable state");
        }
        this.status = TournamentStatus.PAUSED;
        this.pausedAt = Instant.now();
    }

    public void resume() {
        if (status != TournamentStatus.PAUSED) {
            throw new IllegalStateException("Tournament is not paused");
        }
        if (pausedAt != null) {
            this.levelStartTime = levelStartTime.plus(Duration.between(pausedAt, Instant.now()));
            this.pausedAt = null;
        }
        this.status = getPlayingStatus();
    }

    private TournamentStatus getPlayingStatus() {
        if (getPlayersRemaining() == 2) {
            return TournamentStatus.HEADS_UP;
        }
        boolean finalTable = getActiveTables().stream().anyMatch(TournamentTable::isFinalTable);
        return finalTable ? TournamentStatus.FINAL_TABLE : TournamentStatus.RUNNING;
    }

    /**
     * Takes a player out and ends the tournament if only one is left. Call {@link #rebalanceTables()} next.
     */
    public TournamentRegistration eliminatePlayer(UUID playerId) {
        TournamentRegistration eliminated = findRegistration(playerId)
            .orElseThrow(() -> new IllegalArgumentException("Player not found: " + playerId));
        if (eliminated.getStatus().isTerminal()) {
            throw new IllegalStateException("Player already eliminated");
        }

        List<TournamentRegistration> stillIn = registrations.stream()
                .filter(registration -> registration != eliminated && !registration.getStatus().isTerminal())
                .toList();
        int position = stillIn.size() + 1;
        eliminated.eliminate(position, calculatePrizeForPosition(position));
        tables.forEach(table -> table.removePlayer(playerId));

        if (stillIn.size() == 1) {
            completeWithWinner(stillIn.getFirst());
        } else {
            this.status = getPlayingStatus();
        }
        return eliminated;
    }

    public void recordBounty(UUID eliminatorId, UUID eliminatedId) {
        if (tournamentType != TournamentType.BOUNTY) {
            return;
        }

        TournamentRegistration eliminator = findRegistration(eliminatorId)
            .orElseThrow(() -> new IllegalArgumentException("Eliminator not found"));
        TournamentRegistration eliminated = findRegistration(eliminatedId)
            .orElseThrow(() -> new IllegalArgumentException("Eliminated player not found"));

        eliminator.collectBounty(eliminated.getBountyValue());
    }

    private void completeWithWinner(TournamentRegistration winner) {
        // Nobody can win the bounty on the winner's head, so the winner keeps it
        winner.finish(1, calculatePrizeForPosition(1) + winner.getBountyValue());
        getActiveTables().forEach(TournamentTable::close);

        this.status = TournamentStatus.COMPLETED;
        this.endTime = Instant.now();
    }

    /**
     * Closes the tables that are no longer needed and spreads the players evenly over the others. The last
     * one left is the final table.
     */
    public TableChanges rebalanceTables() {
        List<TableChanges.Move> moves = new ArrayList<>();
        List<UUID> closedTableIds = new ArrayList<>();

        LinkedList<TournamentTable> open = new LinkedList<>(getActiveTables());
        int seated = open.stream().mapToInt(TournamentTable::getPlayerCount).sum();
        int needed = Math.max(1, Math.ceilDiv(seated, MAX_PLAYERS_PER_TABLE));
        while (open.size() > needed) {
            sortByPlayers(open);
            TournamentTable closed = open.removeFirst();
            for (UUID playerId : List.copyOf(closed.getPlayerIds())) {
                sortByPlayers(open);
                moves.add(move(playerId, closed, open.getFirst()));
            }
            closed.close();
            closedTableIds.add(closed.getId());
        }

        sortByPlayers(open);
        while (!open.isEmpty() && open.getLast().getPlayerCount() - open.getFirst().getPlayerCount() > 1) {
            moves.add(move(open.getLast().getPlayerIds().getLast(), open.getLast(), open.getFirst()));
            sortByPlayers(open);
        }

        boolean finalTableFormed = !closedTableIds.isEmpty() && open.size() == 1;
        if (finalTableFormed) {
            open.getFirst().setFinalTable(true);
            this.status = getPlayingStatus();
        }
        return new TableChanges(moves, closedTableIds, finalTableFormed);
    }

    private static void sortByPlayers(List<TournamentTable> tables) {
        tables.sort(Comparator.comparingInt(TournamentTable::getPlayerCount));
    }

    private static TableChanges.Move move(UUID playerId, TournamentTable from, TournamentTable to) {
        from.removePlayer(playerId);
        to.seatPlayer(playerId);
        return new TableChanges.Move(playerId, from.getId(), to.getId());
    }

    /** What {@link #rebalanceTables()} did. */
    public record TableChanges(List<Move> moves, List<UUID> closedTableIds, boolean finalTableFormed) {

        public record Move(UUID playerId, UUID fromTableId, UUID toTableId) {
        }

        public boolean isEmpty() {
            return moves.isEmpty() && closedTableIds.isEmpty();
        }
    }

    public TournamentRegistration registerPlayer(UUID playerId, String playerName) {
        validateCanRegister();

        if (isPlayerRegistered(playerId)) {
            throw new IllegalStateException("Player already registered");
        }
        if (registrations.stream().anyMatch(other -> other.getPlayerName().equalsIgnoreCase(playerName))) {
            throw new IllegalStateException("The name " + playerName + " is already taken in this tournament");
        }

        TournamentRegistration registration = new TournamentRegistration(this, playerId, playerName);
        registrations.add(registration);

        return registration;
    }

    /** Gives the player another starting stack. */
    public TournamentRegistration rebuy(UUID playerId) {
        if (!status.isPlayable()) {
            throw new IllegalStateException("Tournament is not in a playable state");
        }
        TournamentRegistration registration = findRegistration(playerId)
            .orElseThrow(() -> new IllegalArgumentException("Player not found: " + playerId));
        registration.rebuy(startingChips);
        this.status = getPlayingStatus();
        return registration;
    }

    private void validateCanRegister() {
        if (!status.allowsRegistration()) {
            throw new IllegalStateException("Registration not allowed in status: " + status);
        }
        if (registrations.size() >= maxPlayers) {
            throw new IllegalStateException("Tournament is full");
        }
    }

    public boolean unregisterPlayer(UUID playerId) {
        if (status != TournamentStatus.REGISTERING) {
            throw new IllegalStateException("Can only unregister during REGISTERING status");
        }

        return registrations.removeIf(r -> r.getPlayerId().equals(playerId));
    }

    public int getPrizePool() {
        int prizePool = buyIn * registrations.size()
                + rebuyAmount * getTotalRebuys()
                + addOnAmount * getTotalAddOns();
        return tournamentType == TournamentType.BOUNTY ? prizePool - getTotalBountyPool() : prizePool;
    }

    private int getTotalBountyPool() {
        return bountyAmount * registrations.size();
    }

    private int getTotalRebuys() {
        return registrations.stream()
                           .mapToInt(TournamentRegistration::getRebuysUsed)
                           .sum();
    }

    private int getTotalAddOns() {
        return registrations.stream()
                           .mapToInt(TournamentRegistration::getAddOnsUsed)
                           .sum();
    }

    /**
     * The winner gets what the others leave: that includes the rounding differences and the shares of the
     * places that nobody takes because too few players took part.
     */
    public int calculatePrizeForPosition(int position) {
        int paidPositions = Math.min(payoutStructure.size(), registrations.size());
        if (position < 1 || position > paidPositions) {
            return 0;
        }
        if (position > 1) {
            return getShareOfPosition(position);
        }
        return getPrizePool() - IntStream.rangeClosed(2, paidPositions).map(this::getShareOfPosition).sum();
    }

    private int getShareOfPosition(int position) {
        return Math.toIntExact((long) getPrizePool() * payoutStructure.get(position - 1) / 100);
    }

    public int getPaidPositions() {
        return payoutStructure.size();
    }

    /** From the start to the end, or until now. */
    public Duration getDuration() {
        if (startTime == null) {
            return Duration.ZERO;
        }
        return Duration.between(startTime, endTime == null ? Instant.now() : endTime);
    }

    public int getPlayersRemaining() {
        return (int) registrations.stream()
                                  .filter(TournamentRegistration::isActive)
                                  .count();
    }

    public List<TournamentRegistration> getActiveRegistrations() {
        return registrations.stream()
                           .filter(TournamentRegistration::isActive)
                           .toList();
    }

    public List<TournamentTable> getActiveTables() {
        return tables.stream()
                     .filter(TournamentTable::isActive)
                     .toList();
    }

    public Optional<TournamentRegistration> findRegistration(UUID playerId) {
        return registrations.stream()
                           .filter(r -> r.getPlayerId().equals(playerId))
                           .findFirst();
    }

    public boolean isPlayerRegistered(UUID playerId) {
        return registrations.stream()
                           .anyMatch(r -> r.getPlayerId().equals(playerId));
    }

    public boolean canStart() {
        return status == TournamentStatus.REGISTERING && 
               registrations.size() >= minPlayers;
    }

    public boolean canRegister() {
        return status.allowsRegistration() && 
               registrations.size() < maxPlayers;
    }

    public Optional<TournamentRegistration> getChipLeader() {
        return getActiveRegistrations().stream()
                                       .max(Comparator.comparingInt(TournamentRegistration::getCurrentChips));
    }

    public int getAverageStack() {
        List<TournamentRegistration> active = getActiveRegistrations();
        if (active.isEmpty()) return 0;

        int totalChips = active.stream()
                               .mapToInt(TournamentRegistration::getCurrentChips)
                               .sum();
        return totalChips / active.size();
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public UUID getOrganizerId() { return organizerId; }
    public TournamentType getTournamentType() { return tournamentType; }
    public TournamentStatus getStatus() { return status; }
    public BlindStructure getBlindStructure() { return blindStructure; }
    public List<TournamentTable> getTables() { return Collections.unmodifiableList(tables); }
    public List<TournamentRegistration> getRegistrations() { return Collections.unmodifiableList(registrations); }
    public int getStartingChips() { return startingChips; }
    public int getMinPlayers() { return minPlayers; }
    public int getMaxPlayers() { return maxPlayers; }
    public int getCurrentLevel() { return currentLevel; }
    public int getBuyIn() { return buyIn; }
    public int getRebuyAmount() { return rebuyAmount; }
    public int getRebuyDeadlineLevel() { return rebuyDeadlineLevel; }
    public int getMaxRebuys() { return maxRebuys; }
    public int getAddOnAmount() { return addOnAmount; }
    public int getBountyAmount() { return bountyAmount; }
    public List<Integer> getPayoutStructure() { return Collections.unmodifiableList(payoutStructure); }
    public Instant getLevelStartTime() { return levelStartTime; }
    public Instant getPausedAt() { return pausedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getStartTime() { return startTime; }
    public Instant getEndTime() { return endTime; }
    public Long getVersion() { return version; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        return id != null && id.equals(((Tournament) o).id);
    }

    @Override
    public int hashCode() {
        return Tournament.class.hashCode();
    }

    @Override
    public String toString() {
        return String.format("Tournament{id=%s, name='%s', type=%s, status=%s, players=%d/%d}",
                             id, name, tournamentType, status, registrations.size(), maxPlayers);
    }

    public static class TournamentBuilder {
        private final Tournament tournament;
        private Integer rebuyAmount;
        private Integer addOnAmount;
        private Integer bountyAmount;

        private TournamentBuilder(String name) {
            this.tournament = new Tournament();
            this.tournament.name = Objects.requireNonNull(name, "Tournament name is required");
        }

        /** Also sets the usual size and blinds of this type, so call it before the methods that change them. */
        public TournamentBuilder type(TournamentType type) {
            tournament.tournamentType = type;
            tournament.configureForType(type);
            return this;
        }

        public TournamentBuilder organizer(UUID userId) {
            tournament.organizerId = userId;
            return this;
        }

        public TournamentBuilder blindStructure(BlindStructure structure) {
            tournament.blindStructure = structure;
            return this;
        }

        public TournamentBuilder startingChips(int chips) {
            tournament.startingChips = chips;
            return this;
        }

        public TournamentBuilder players(int min, int max) {
            tournament.minPlayers = min;
            tournament.maxPlayers = max;
            return this;
        }

        public TournamentBuilder buyIn(int amount) {
            tournament.buyIn = amount;
            return this;
        }

        public TournamentBuilder rebuy(int amount, int deadlineLevel, int maxRebuys) {
            this.rebuyAmount = amount;
            tournament.rebuyDeadlineLevel = deadlineLevel;
            tournament.maxRebuys = maxRebuys;
            return this;
        }

        public TournamentBuilder addOn(int amount) {
            this.addOnAmount = amount;
            return this;
        }

        public TournamentBuilder bounty(int amount) {
            this.bountyAmount = amount;
            return this;
        }

        public TournamentBuilder payoutStructure(List<Integer> percentages) {
            tournament.payoutStructure = new ArrayList<>(percentages);
            return this;
        }

        public Tournament build() {
            // The prices that were not given depend on the buy-in, which is only known now
            tournament.setPricesForType();
            if (rebuyAmount != null) {
                tournament.rebuyAmount = rebuyAmount;
            }
            if (addOnAmount != null) {
                tournament.addOnAmount = addOnAmount;
            }
            if (bountyAmount != null) {
                tournament.bountyAmount = bountyAmount;
            }
            return tournament;
        }
    }
}
