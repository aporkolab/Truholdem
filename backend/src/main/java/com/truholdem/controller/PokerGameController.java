package com.truholdem.controller;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.truholdem.config.api.ApiV1Config;
import com.truholdem.dto.GameResponse;
import com.truholdem.dto.PlayerActionRequest;
import com.truholdem.mapper.GameMapper;
import com.truholdem.model.Game;
import com.truholdem.model.PlayerInfo;
import com.truholdem.model.User;
import com.truholdem.service.GameAuthorizationService;
import com.truholdem.service.PokerGameService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

@RestController
@ApiV1Config
@RequestMapping("/poker/game")
@Tag(name = "Poker Game", description = """
        Cash games. Login is optional: the seats of a guest game can be used by anybody who knows its random
        ids, the seats of a logged-in user only by that user. Hidden cards come back as an empty hand.""")
public class PokerGameController {

    private final PokerGameService pokerGameService;
    private final GameAuthorizationService authorizationService;
    private final GameMapper gameMapper;

    public PokerGameController(
            PokerGameService pokerGameService,
            GameAuthorizationService authorizationService,
            GameMapper gameMapper) {
        this.pokerGameService = pokerGameService;
        this.authorizationService = authorizationService;
        this.gameMapper = gameMapper;
    }

    @PostMapping("/start")
    @Operation(
            summary = "Start a new game",
            description = "Seats 2 to 10 humans and bots, posts the blinds and deals the first hand.")
    @ApiResponse(responseCode = "201", description = "Game created")
    @ApiResponse(responseCode = "400", description = "Invalid players")
    public ResponseEntity<GameResponse> startGame(
            @RequestBody @NotEmpty(message = "Players list cannot be empty") List<@Valid PlayerInfo> players,
            @AuthenticationPrincipal User user) {
        Game game = pokerGameService.createNewGame(players, idOf(user));
        return ResponseEntity.status(HttpStatus.CREATED).body(gameMapper.toResponse(game, idOf(user)));
    }

    @GetMapping("/{gameId}")
    @Operation(summary = "Get the current state of a game")
    @ApiResponse(responseCode = "200", description = "Game found")
    @ApiResponse(responseCode = "404", description = "Game not found")
    public ResponseEntity<GameResponse> getGameStatus(
            @PathVariable UUID gameId,
            @AuthenticationPrincipal User user) {
        Game game = pokerGameService.getGame(gameId)
                .orElseThrow(() -> new NoSuchElementException("Game not found: " + gameId));
        return ResponseEntity.ok(gameMapper.toResponse(game, idOf(user)));
    }

    @PostMapping("/{gameId}/player/{playerId}/action")
    @Operation(
            summary = "Act for a player",
            description = """
                    - FOLD: give up the hand
                    - CHECK: pass when there is nothing to call
                    - CALL: match the current bet
                    - BET, RAISE: bet up to `amount`, which is the player's total bet on this street
                    - ALL_IN: bet everything""")
    @ApiResponse(responseCode = "200", description = "Action executed")
    @ApiResponse(responseCode = "400", description = "Invalid amount")
    @ApiResponse(responseCode = "403", description = "The seat belongs to somebody else")
    @ApiResponse(responseCode = "404", description = "Game or player not found")
    @ApiResponse(responseCode = "409", description = "Not this player's turn, or the action is not allowed now")
    public ResponseEntity<GameResponse> playerAction(
            @PathVariable UUID gameId,
            @Parameter(description = "The player who acts") @PathVariable UUID playerId,
            @RequestBody @Valid PlayerActionRequest request,
            @AuthenticationPrincipal User user) {
        authorizationService.checkCanPlay(gameId, playerId, idOf(user));
        Game game = pokerGameService.playerAct(gameId, playerId, request.getAction(), request.getAmount());
        return ResponseEntity.ok(gameMapper.toResponse(game, idOf(user)));
    }

    @PostMapping("/{gameId}/bot/{botId}/action")
    @Operation(summary = "Let a bot act", description = "The bot decides by itself. It must be its turn.")
    @ApiResponse(responseCode = "200", description = "The bot has acted")
    @ApiResponse(responseCode = "403", description = "You have no seat in this game")
    @ApiResponse(responseCode = "404", description = "Game or bot not found")
    @ApiResponse(responseCode = "409", description = "Not this bot's turn, or the player is not a bot")
    public ResponseEntity<GameResponse> executeBotAction(
            @PathVariable UUID gameId,
            @PathVariable UUID botId,
            @AuthenticationPrincipal User user) {
        authorizationService.checkCanAdvance(gameId, idOf(user));
        Game game = pokerGameService.executeBotAction(gameId, botId);
        return ResponseEntity.ok(gameMapper.toResponse(game, idOf(user)));
    }

    @PostMapping("/{gameId}/new-hand")
    @Operation(
            summary = "Deal the next hand",
            description = "Players without chips leave the table, and the button and the blinds move on.")
    @ApiResponse(responseCode = "200", description = "New hand dealt")
    @ApiResponse(responseCode = "403", description = "You have no seat in this game")
    @ApiResponse(responseCode = "404", description = "Game not found")
    @ApiResponse(responseCode = "409", description = "The hand is not over, or only one player has chips left")
    public ResponseEntity<GameResponse> startNewHand(
            @PathVariable UUID gameId,
            @AuthenticationPrincipal User user) {
        authorizationService.checkCanAdvance(gameId, idOf(user));
        return ResponseEntity.ok(gameMapper.toResponse(pokerGameService.startNewHand(gameId), idOf(user)));
    }

    private static UUID idOf(User user) {
        return user == null ? null : user.getId();
    }
}
