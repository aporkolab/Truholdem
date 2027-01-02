package com.truholdem.service;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.truholdem.domain.event.TournamentCompleted;
import com.truholdem.domain.event.TournamentCreated;
import com.truholdem.domain.event.TournamentEvent;
import com.truholdem.domain.event.TournamentLevelAdvanced;
import com.truholdem.domain.event.TournamentPlayerEliminated;
import com.truholdem.domain.event.TournamentPlayerRegistered;
import com.truholdem.domain.event.TournamentStarted;
import com.truholdem.domain.event.TournamentTableCreated;
import com.truholdem.domain.event.TournamentTablesRebalanced;
import com.truholdem.dto.CreateTournamentRequest;
import com.truholdem.exception.ResourceNotFoundException;
import com.truholdem.model.BlindLevel;
import com.truholdem.model.BlindStructure;
import com.truholdem.model.Tournament;
import com.truholdem.model.TournamentRegistration;
import com.truholdem.model.TournamentStatus;
import com.truholdem.model.TournamentTable;
import com.truholdem.model.TournamentType;
import com.truholdem.repository.TournamentRegistrationRepository;
import com.truholdem.repository.TournamentRepository;
import com.truholdem.repository.TournamentTableRepository;

/**
 * Runs the tournaments: registration, seating, blind levels, eliminations and prizes. The rules are in
 * {@link Tournament}. Blind levels are advanced by {@link TournamentClockService}.
 */
@Service
@Transactional
public class TournamentService {

    private static final Logger log = LoggerFactory.getLogger(TournamentService.class);

    private static final int DEFAULT_REBUY_DEADLINE_LEVEL = 6;
    private static final int DEFAULT_MAX_REBUYS = 3;
    private static final int TOP_FINISHERS = 10;

    private final TournamentRepository tournamentRepository;
    private final TournamentRegistrationRepository registrationRepository;
    private final TournamentTableRepository tableRepository;
    private final ApplicationEventPublisher eventPublisher;

    public TournamentService(TournamentRepository tournamentRepository,
                             TournamentRegistrationRepository registrationRepository,
                             TournamentTableRepository tableRepository,
                             ApplicationEventPublisher eventPublisher) {
        this.tournamentRepository = tournamentRepository;
        this.registrationRepository = registrationRepository;
        this.tableRepository = tableRepository;
        this.eventPublisher = eventPublisher;
    }

    // ---- Before the start ----

    /**
     * @param organizerId the user who may start and pause the tournament, besides the admins
     */
    public Tournament createTournament(CreateTournamentRequest request, UUID organizerId) {
        validate(request);
        Tournament tournament = tournamentRepository.save(build(request, organizerId));

        publish(new TournamentCreated(
                tournament.getId(),
                tournament.getName(),
                tournament.getTournamentType(),
                tournament.getBuyIn(),
                tournament.getStartingChips(),
                tournament.getMaxPlayers()));
        log.info("Created tournament {} ({})", tournament.getId(), tournament.getTournamentType());
        return tournament;
    }

    private static void validate(CreateTournamentRequest request) {
        if (request.minPlayers() > request.maxPlayers()) {
            throw new IllegalArgumentException("Min players cannot exceed max players");
        }
        if (request.bountyAmount() != null && request.bountyAmount() > request.buyIn()) {
            throw new IllegalArgumentException("The bounty is paid from the buy-in, so it cannot be higher");
        }
        List<Integer> payouts = request.payoutStructure();
        if (payouts != null && !payouts.isEmpty()
                && payouts.stream().mapToInt(Integer::intValue).sum() != 100) {
            throw new IllegalArgumentException("The payout percentages must add up to 100");
        }
    }

    private static Tournament build(CreateTournamentRequest request, UUID organizerId) {
        Tournament.TournamentBuilder builder = Tournament.builder(request.name())
                .type(request.type())
                .organizer(organizerId)
                .startingChips(request.startingChips())
                .players(request.minPlayers(), request.maxPlayers())
                .buyIn(request.buyIn())
                .blindStructure(getBlindStructure(request));

        if (isPositive(request.rebuyAmount())) {
            builder.rebuy(
                    request.rebuyAmount(),
                    request.rebuyDeadlineLevel() == null
                            ? DEFAULT_REBUY_DEADLINE_LEVEL : request.rebuyDeadlineLevel(),
                    request.maxRebuys() == null ? DEFAULT_MAX_REBUYS : request.maxRebuys());
        }
        if (isPositive(request.addOnAmount())) {
            builder.addOn(request.addOnAmount());
        }
        if (isPositive(request.bountyAmount())) {
            builder.bounty(request.bountyAmount());
        }
        if (request.payoutStructure() != null && !request.payoutStructure().isEmpty()) {
            builder.payoutStructure(request.payoutStructure());
        }
        return builder.build();
    }

    private static BlindStructure getBlindStructure(CreateTournamentRequest request) {
        String defaultType = request.type() == TournamentType.SIT_AND_GO ? "TURBO" : "STANDARD";
        String type = request.blindStructureType() == null ? defaultType : request.blindStructureType();
        BlindStructure structure = switch (type.toUpperCase(Locale.ROOT)) {
            case "TURBO" -> BlindStructure.turbo();
            case "STANDARD" -> BlindStructure.standard();
            case "DEEP" -> BlindStructure.deep();
            default -> throw new IllegalArgumentException("Unknown blind structure: " + type);
        };
        return request.levelDurationMinutes() == null
                ? structure
                : BlindStructure.custom(structure.getLevels(), request.levelDurationMinutes());
    }

    private static boolean isPositive(Integer amount) {
        return amount != null && amount > 0;
    }

    /** Also starts a sit-and-go as soon as it is full. */
    public TournamentRegistration registerPlayer(UUID tournamentId, UUID playerId, String playerName) {
        Tournament tournament = findTournament(tournamentId);
        tournament.registerPlayer(playerId, playerName);
        tournament = tournamentRepository.save(tournament);

        publish(new TournamentPlayerRegistered(
                tournamentId,
                playerId,
                playerName,
                tournament.getRegistrations().size(),
                tournament.getMaxPlayers()));

        if (tournament.getTournamentType() == TournamentType.SIT_AND_GO && !tournament.canRegister()) {
            start(tournament);
        }
        return findRegistration(tournament, playerId);
    }

    public void unregisterPlayer(UUID tournamentId, UUID playerId) {
        Tournament tournament = findTournament(tournamentId);
        if (!tournament.unregisterPlayer(playerId)) {
            throw new IllegalStateException("Player not found in tournament");
        }
        tournamentRepository.save(tournament);
    }

    // ---- Running ----

    public void startTournament(UUID tournamentId) {
        start(findTournament(tournamentId));
    }

    private void start(Tournament notStarted) {
        notStarted.start();
        // The tables only have ids once they are saved
        Tournament tournament = tournamentRepository.save(notStarted);
        List<TournamentTable> tables = tournament.getActiveTables();

        publish(new TournamentStarted(
                tournament.getId(),
                tournament.getRegistrations().size(),
                tables.size(),
                tournament.getPrizePool()));
        tables.forEach(table -> publish(new TournamentTableCreated(
                tournament.getId(),
                table.getId(),
                table.getTableNumber(),
                table.getPlayerIds(),
                table.isFinalTable())));
        log.info("Started tournament {} with {} players at {} tables",
                tournament.getId(), tournament.getRegistrations().size(), tables.size());
    }

    /** Stops the clock until {@link #resumeTournament(UUID)}. */
    public void pauseTournament(UUID tournamentId) {
        Tournament tournament = findTournament(tournamentId);
        tournament.pause();
        tournamentRepository.save(tournament);
        log.info("Paused tournament {}", tournamentId);
    }

    public void resumeTournament(UUID tournamentId) {
        Tournament tournament = findTournament(tournamentId);
        tournament.resume();
        tournamentRepository.save(tournament);
        log.info("Resumed tournament {}", tournamentId);
    }

    public void advanceLevel(UUID tournamentId) {
        advanceLevel(findTournament(tournamentId));
    }

    /** Does nothing if the level is still running, for example because another node was faster. */
    public void advanceLevelIfDue(UUID tournamentId) {
        Tournament tournament = findTournament(tournamentId);
        if (tournament.shouldAdvanceLevel()) {
            advanceLevel(tournament);
        }
    }

    private void advanceLevel(Tournament tournament) {
        tournament.advanceLevel();
        tournamentRepository.save(tournament);

        BlindLevel blinds = tournament.getCurrentBlindLevel();
        publish(new TournamentLevelAdvanced(
                tournament.getId(),
                tournament.getCurrentLevel(),
                blinds.getSmallBlind(),
                blinds.getBigBlind(),
                blinds.getAnte(),
                tournament.getPlayersRemaining()));
        log.info("Tournament {} is at level {} ({}/{})", tournament.getId(),
                tournament.getCurrentLevel(), blinds.getSmallBlind(), blinds.getBigBlind());
    }

    public void handlePlayerElimination(UUID tournamentId, UUID playerId) {
        handlePlayerElimination(tournamentId, playerId, null);
    }

    /**
     * @param eliminatedBy the player who won the bounty, if any
     */
    public void handlePlayerElimination(UUID tournamentId, UUID playerId, UUID eliminatedBy) {
        Tournament tournament = findTournament(tournamentId);
        findRegistration(tournament, playerId);

        TournamentRegistration eliminated = tournament.eliminatePlayer(playerId);
        if (eliminatedBy != null) {
            tournament.recordBounty(eliminatedBy, playerId);
        }
        publish(new TournamentPlayerEliminated(
                tournamentId,
                playerId,
                eliminated.getPlayerName(),
                eliminated.getFinishPosition(),
                tournament.calculatePrizeForPosition(eliminated.getFinishPosition()),
                tournament.getPlayersRemaining(),
                eliminatedBy));
        log.info("Player {} finished tournament {} in place {}",
                playerId, tournamentId, eliminated.getFinishPosition());

        if (tournament.getStatus() == TournamentStatus.COMPLETED) {
            publishCompleted(tournament);
        } else {
            rebalanceTables(tournament);
        }
        tournamentRepository.save(tournament);
    }

    public void rebalanceTables(UUID tournamentId) {
        Tournament tournament = findTournament(tournamentId);
        rebalanceTables(tournament);
        tournamentRepository.save(tournament);
    }

    private void rebalanceTables(Tournament tournament) {
        Tournament.TableChanges changes = tournament.rebalanceTables();
        if (changes.isEmpty()) {
            return;
        }
        publish(new TournamentTablesRebalanced(
                tournament.getId(),
                tournament.getActiveTables().size(),
                changes.moves().stream()
                        .map(move -> new TournamentTablesRebalanced.PlayerMove(
                                move.playerId(), move.fromTableId(), move.toTableId()))
                        .toList(),
                changes.closedTableIds(),
                changes.finalTableFormed()));
    }

    private void publishCompleted(Tournament tournament) {
        List<TournamentCompleted.FinishResult> finishers = tournament.getRegistrations().stream()
                .filter(registration -> registration.getFinishPosition() != null)
                .map(registration -> new TournamentCompleted.FinishResult(
                        registration.getFinishPosition(),
                        registration.getPlayerId(),
                        registration.getPlayerName(),
                        registration.getPrizeWon()))
                .sorted((a, b) -> Integer.compare(a.position(), b.position()))
                .limit(TOP_FINISHERS)
                .toList();
        TournamentCompleted.FinishResult winner = finishers.getFirst();

        publish(new TournamentCompleted(
                tournament.getId(),
                winner.playerId(),
                winner.playerName(),
                tournament.getPrizePool(),
                tournament.getRegistrations().size(),
                tournament.getCurrentLevel(),
                tournament.getDuration(),
                finishers));
        log.info("Tournament {} is over, player {} won", tournament.getId(), winner.playerId());
    }

    public TournamentRegistration processRebuy(UUID tournamentId, UUID playerId) {
        Tournament tournament = findTournament(tournamentId);
        findRegistration(tournament, playerId);

        TournamentRegistration registration = tournament.rebuy(playerId);
        tournamentRepository.save(tournament);
        log.info("Player {} bought in again to tournament {}", playerId, tournamentId);
        return registration;
    }

    // ---- Lookup ----

    @Transactional(readOnly = true)
    public Tournament getTournament(UUID tournamentId) {
        return load(findTournament(tournamentId));
    }

    @Transactional(readOnly = true)
    public List<Tournament> getOpenTournaments() {
        return load(tournamentRepository.findOpenTournaments());
    }

    @Transactional(readOnly = true)
    public List<Tournament> getRunningTournaments() {
        return load(tournamentRepository.findRunningTournaments());
    }

    /**
     * @param status OPEN, RUNNING, PAUSED, COMPLETED or ALL (the newest ones)
     */
    @Transactional(readOnly = true)
    public List<Tournament> getTournamentsByStatus(String status) {
        return load(switch (status == null ? "ALL" : status.toUpperCase(Locale.ROOT)) {
            case "ALL" -> tournamentRepository.findTop20ByOrderByCreatedAtDesc();
            case "OPEN", "REGISTERING" -> tournamentRepository.findOpenTournaments();
            case "RUNNING", "ACTIVE" -> tournamentRepository.findRunningTournaments();
            case "PAUSED" -> tournamentRepository.findPausedTournaments();
            case "COMPLETED" -> tournamentRepository.findRecentlyCompleted();
            default -> throw new IllegalArgumentException("Unknown tournament status: " + status);
        });
    }

    /** Players who are still in first, by chips, then the others by finishing place. */
    @Transactional(readOnly = true)
    public List<TournamentRegistration> getLeaderboard(UUID tournamentId) {
        findTournament(tournamentId);
        return registrationRepository.findByTournamentIdOrderByChipsDesc(tournamentId);
    }

    @Transactional(readOnly = true)
    public List<TournamentTable> getTournamentTables(UUID tournamentId) {
        findTournament(tournamentId);
        return tableRepository.findActiveTablesByTournament(tournamentId);
    }

    @Transactional(readOnly = true)
    public TournamentTable getTournamentTable(UUID tournamentId, UUID tableId) {
        return tableRepository.findByIdAndTournamentId(tableId, tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Table not found: " + tableId));
    }

    /** The collections are lazy and the callers read them after the transaction. */
    private static List<Tournament> load(List<Tournament> tournaments) {
        tournaments.forEach(TournamentService::load);
        return tournaments;
    }

    private static Tournament load(Tournament tournament) {
        tournament.getRegistrations().size();
        tournament.getTables().size();
        return tournament;
    }

    private Tournament findTournament(UUID tournamentId) {
        return tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found: " + tournamentId));
    }

    private static TournamentRegistration findRegistration(Tournament tournament, UUID playerId) {
        return tournament.findRegistration(playerId)
                .orElseThrow(() -> new ResourceNotFoundException("Player not found in tournament"));
    }

    private void publish(TournamentEvent event) {
        eventPublisher.publishEvent(event);
    }
}
