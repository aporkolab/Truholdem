package com.truholdem.controller;

import com.truholdem.config.api.ApiV1Config;
import com.truholdem.dto.CreateTournamentRequest;
import com.truholdem.dto.LeaderboardEntryDto;
import com.truholdem.dto.RebuyRequest;
import com.truholdem.dto.RegisterForTournamentRequest;
import com.truholdem.dto.TournamentDetailResponse;
import com.truholdem.dto.TournamentDetailResponse.BlindLevelInfo;
import com.truholdem.dto.TournamentDetailResponse.TableSummary;
import com.truholdem.dto.TournamentSummaryResponse;
import com.truholdem.model.Tournament;
import com.truholdem.model.TournamentRegistration;
import com.truholdem.model.TournamentTable;
import com.truholdem.model.User;
import com.truholdem.service.TournamentAuthorizationService;
import com.truholdem.service.TournamentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

@RestController
@ApiV1Config
@RequestMapping("/tournaments")
@Tag(name = "Tournaments", description = "Tournament management - create, register, control MTTs")
@SecurityRequirement(name = "bearerAuth")
public class TournamentController {

    private final TournamentService tournamentService;
    private final TournamentAuthorizationService authorizationService;

    public TournamentController(TournamentService tournamentService,
                                TournamentAuthorizationService authorizationService) {
        this.tournamentService = tournamentService;
        this.authorizationService = authorizationService;
    }

    @PostMapping
    @Operation(summary = "Create a new tournament", description = "The creator becomes the organizer, who may start, pause and resume the tournament. A sit-and-go starts by itself when it is full.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Tournament created successfully"),
        @ApiResponse(responseCode = "400", description = "Invalid tournament configuration")
    })
    public ResponseEntity<TournamentDetailResponse> createTournament(
            @Valid @RequestBody CreateTournamentRequest request,
            @AuthenticationPrincipal User user) {
        Tournament tournament = tournamentService.createTournament(request, user.getId());
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(TournamentDetailResponse.from(tournament));
    }

    @GetMapping
    @Operation(summary = "List tournaments", description = "Returns a list of tournaments, optionally filtered by status")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "List of tournaments"),
        @ApiResponse(responseCode = "400", description = "Unknown status")
    })
    public ResponseEntity<List<TournamentSummaryResponse>> listTournaments(
            @Parameter(description = "Filter by status: OPEN, RUNNING, PAUSED, COMPLETED, or ALL")
            @RequestParam(required = false, defaultValue = "all") String status) {
        return ResponseEntity.ok(tournamentService.getTournamentsByStatus(status).stream()
            .map(TournamentSummaryResponse::from)
            .toList());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get tournament details", description = "Returns detailed information about a specific tournament")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Tournament details"),
        @ApiResponse(responseCode = "404", description = "Tournament not found")
    })
    public ResponseEntity<TournamentDetailResponse> getTournament(
            @Parameter(description = "Tournament ID")
            @PathVariable UUID id) {
        return ResponseEntity.ok(getDetails(id));
    }

    @PostMapping("/{id}/register")
    @Operation(summary = "Register for tournament",
               description = "Registers the logged-in user. Everything in the body is optional; only admins can register somebody else.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Registration successful"),
        @ApiResponse(responseCode = "403", description = "Not your own player ID"),
        @ApiResponse(responseCode = "404", description = "Tournament not found"),
        @ApiResponse(responseCode = "409", description = "Already registered, name taken, tournament full or started")
    })
    public ResponseEntity<TournamentDetailResponse> registerForTournament(
            @Parameter(description = "Tournament ID")
            @PathVariable UUID id,
            @Valid @RequestBody(required = false) RegisterForTournamentRequest request,
            @AuthenticationPrincipal User user) {
        UUID playerId = request == null || request.playerId() == null ? user.getId() : request.playerId();
        String playerName = request == null || request.playerName() == null
            ? user.getUsername() : request.playerName();
        authorizationService.checkActsForThemselves(playerId, user);

        tournamentService.registerPlayer(id, playerId, playerName);
        return ResponseEntity.ok(getDetails(id));
    }

    @DeleteMapping("/{id}/register/{playerId}")
    @Operation(summary = "Unregister from tournament",
               description = "Only before the start. Only admins can unregister somebody else.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Unregistration successful"),
        @ApiResponse(responseCode = "403", description = "Not your own player ID"),
        @ApiResponse(responseCode = "404", description = "Tournament not found"),
        @ApiResponse(responseCode = "409", description = "Not registered, or the tournament has started")
    })
    public ResponseEntity<Void> unregisterFromTournament(
            @Parameter(description = "Tournament ID")
            @PathVariable UUID id,
            @Parameter(description = "Player ID")
            @PathVariable UUID playerId,
            @AuthenticationPrincipal User user) {
        authorizationService.checkActsForThemselves(playerId, user);
        tournamentService.unregisterPlayer(id, playerId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/start")
    @Operation(summary = "Start tournament", description = "Seats the players and starts the clock (organizer or admin only)")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Tournament started"),
        @ApiResponse(responseCode = "403", description = "Not the organizer"),
        @ApiResponse(responseCode = "404", description = "Tournament not found"),
        @ApiResponse(responseCode = "409", description = "Not enough players or already started")
    })
    public ResponseEntity<TournamentDetailResponse> startTournament(
            @Parameter(description = "Tournament ID")
            @PathVariable UUID id,
            @AuthenticationPrincipal User user) {
        authorizationService.checkIsOrganizer(id, user);
        tournamentService.startTournament(id);
        return ResponseEntity.ok(getDetails(id));
    }

    @PostMapping("/{id}/pause")
    @Operation(summary = "Pause tournament", description = "Stops the clock of a running tournament (organizer or admin only)")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Tournament paused"),
        @ApiResponse(responseCode = "403", description = "Not the organizer"),
        @ApiResponse(responseCode = "404", description = "Tournament not found"),
        @ApiResponse(responseCode = "409", description = "Tournament is not running")
    })
    public ResponseEntity<TournamentDetailResponse> pauseTournament(
            @Parameter(description = "Tournament ID")
            @PathVariable UUID id,
            @AuthenticationPrincipal User user) {
        authorizationService.checkIsOrganizer(id, user);
        tournamentService.pauseTournament(id);
        return ResponseEntity.ok(getDetails(id));
    }

    @PostMapping("/{id}/resume")
    @Operation(summary = "Resume tournament", description = "Lets the clock of a paused tournament run on (organizer or admin only)")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Tournament resumed"),
        @ApiResponse(responseCode = "403", description = "Not the organizer"),
        @ApiResponse(responseCode = "404", description = "Tournament not found"),
        @ApiResponse(responseCode = "409", description = "Tournament is not paused")
    })
    public ResponseEntity<TournamentDetailResponse> resumeTournament(
            @Parameter(description = "Tournament ID")
            @PathVariable UUID id,
            @AuthenticationPrincipal User user) {
        authorizationService.checkIsOrganizer(id, user);
        tournamentService.resumeTournament(id);
        return ResponseEntity.ok(getDetails(id));
    }

    @GetMapping("/{id}/tables")
    @Operation(summary = "Get tournament tables", description = "Returns all active tables in the tournament")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "List of tables"),
        @ApiResponse(responseCode = "404", description = "Tournament not found")
    })
    public ResponseEntity<List<TableSummary>> getTournamentTables(
            @Parameter(description = "Tournament ID")
            @PathVariable UUID id) {
        return ResponseEntity.ok(tournamentService.getTournamentTables(id).stream()
            .map(TableSummary::from)
            .toList());
    }

    @GetMapping("/{id}/tables/{tableId}")
    @Operation(summary = "Get specific table", description = "Returns details of a specific table in the tournament")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Table details"),
        @ApiResponse(responseCode = "404", description = "Tournament or table not found")
    })
    public ResponseEntity<TableDetailResponse> getTournamentTable(
            @Parameter(description = "Tournament ID")
            @PathVariable UUID id,
            @Parameter(description = "Table ID")
            @PathVariable UUID tableId) {
        return ResponseEntity.ok(TableDetailResponse.from(tournamentService.getTournamentTable(id, tableId)));
    }

    @GetMapping("/{id}/leaderboard")
    @Operation(summary = "Get tournament leaderboard", description = "Players who are still in by chip count, then the others by finishing place")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Leaderboard entries"),
        @ApiResponse(responseCode = "404", description = "Tournament not found")
    })
    public ResponseEntity<List<LeaderboardEntryDto>> getLeaderboard(
            @Parameter(description = "Tournament ID")
            @PathVariable UUID id) {
        List<TournamentRegistration> registrations = tournamentService.getLeaderboard(id);
        return ResponseEntity.ok(IntStream.range(0, registrations.size())
            .mapToObj(i -> LeaderboardEntryDto.from(registrations.get(i), i + 1))
            .toList());
    }

    @GetMapping("/{id}/blinds")
    @Operation(summary = "Get blind levels", description = "Returns current and next blind levels with time remaining")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Blind level information"),
        @ApiResponse(responseCode = "404", description = "Tournament not found")
    })
    public ResponseEntity<BlindInfoResponse> getBlindInfo(
            @Parameter(description = "Tournament ID")
            @PathVariable UUID id) {
        return ResponseEntity.ok(BlindInfoResponse.from(tournamentService.getTournament(id)));
    }

    @PostMapping("/{id}/rebuy")
    @Operation(summary = "Request rebuy", description = "Buys another starting stack in a rebuy tournament. Only admins can do this for somebody else.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Rebuy successful"),
        @ApiResponse(responseCode = "403", description = "Not your own player ID"),
        @ApiResponse(responseCode = "404", description = "Tournament or player not found"),
        @ApiResponse(responseCode = "409", description = "Rebuy not allowed (any more)")
    })
    public ResponseEntity<RebuyResponse> requestRebuy(
            @Parameter(description = "Tournament ID")
            @PathVariable UUID id,
            @Valid @RequestBody RebuyRequest request,
            @AuthenticationPrincipal User user) {
        authorizationService.checkActsForThemselves(request.playerId(), user);
        return ResponseEntity.ok(RebuyResponse.from(tournamentService.processRebuy(id, request.playerId())));
    }

    private TournamentDetailResponse getDetails(UUID id) {
        return TournamentDetailResponse.from(tournamentService.getTournament(id));
    }

    public record TableDetailResponse(
        UUID id,
        int tableNumber,
        List<UUID> playerIds,
        int playerCount,
        boolean isFinalTable,
        boolean isActive
    ) {
        public static TableDetailResponse from(TournamentTable table) {
            return new TableDetailResponse(
                table.getId(),
                table.getTableNumber(),
                table.getPlayerIds(),
                table.getPlayerCount(),
                table.isFinalTable(),
                table.isActive()
            );
        }
    }

    /**
     * @param nextBlinds null at the last level
     */
    public record BlindInfoResponse(
        int currentLevel,
        BlindLevelInfo currentBlinds,
        BlindLevelInfo nextBlinds,
        long secondsToNextLevel,
        int levelDurationMinutes
    ) {
        public static BlindInfoResponse from(Tournament tournament) {
            return new BlindInfoResponse(
                tournament.getCurrentLevel(),
                BlindLevelInfo.current(tournament),
                BlindLevelInfo.next(tournament),
                tournament.getTimeToNextLevel().toSeconds(),
                tournament.getBlindStructure().getLevelDurationMinutes()
            );
        }
    }

    public record RebuyResponse(
        UUID playerId,
        String playerName,
        int newChipCount,
        int rebuysUsed,
        int rebuysRemaining,
        boolean canRebuyAgain
    ) {
        public static RebuyResponse from(TournamentRegistration reg) {
            int maxRebuys = reg.getTournament().getMaxRebuys();
            return new RebuyResponse(
                reg.getPlayerId(),
                reg.getPlayerName(),
                reg.getCurrentChips(),
                reg.getRebuysUsed(),
                maxRebuys - reg.getRebuysUsed(),
                reg.canRebuy()
            );
        }
    }
}
