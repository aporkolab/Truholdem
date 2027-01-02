package com.truholdem.service;

import static java.util.stream.Collectors.joining;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.truholdem.dto.PlayerActionMessageDto;
import com.truholdem.dto.ShowdownResult;
import com.truholdem.dto.ShowdownResult.ShownHand;
import com.truholdem.dto.ShowdownResult.WinnerInfo;
import com.truholdem.model.Card;
import com.truholdem.model.Deck;
import com.truholdem.model.Game;
import com.truholdem.model.GamePhase;
import com.truholdem.model.HandRanking;
import com.truholdem.model.Player;
import com.truholdem.model.PlayerAction;
import com.truholdem.model.PlayerInfo;
import com.truholdem.model.Pot;
import com.truholdem.repository.GameRepository;

/**
 * Runs no-limit Texas Hold'em cash games.
 */
@Service
@Transactional
public class PokerGameService {

    private static final Logger logger = LoggerFactory.getLogger(PokerGameService.class);

    private static final int MIN_PLAYERS = 2;
    private static final int MAX_PLAYERS = 10;
    private static final String WON_WITHOUT_SHOWDOWN = "All opponents folded";

    private final GameRepository gameRepository;
    private final HandEvaluator handEvaluator;
    private final HandHistoryService handHistoryService;
    private final PlayerStatisticsService playerStatisticsService;
    private final GameNotificationService notificationService;
    private final AdvancedBotAIService botAIService;
    private final GameMetricsService metricsService;

    public PokerGameService(
            GameRepository gameRepository,
            HandEvaluator handEvaluator,
            HandHistoryService handHistoryService,
            PlayerStatisticsService playerStatisticsService,
            GameNotificationService notificationService,
            AdvancedBotAIService botAIService,
            GameMetricsService metricsService) {
        this.gameRepository = gameRepository;
        this.handEvaluator = handEvaluator;
        this.handHistoryService = handHistoryService;
        this.playerStatisticsService = playerStatisticsService;
        this.notificationService = notificationService;
        this.botAIService = botAIService;
        this.metricsService = metricsService;
    }

    /** Starts a game in which nobody is logged in. */
    public Game createNewGame(List<PlayerInfo> playersInfo) {
        return createNewGame(playersInfo, null);
    }

    /**
     * Seats the players and starts the first hand.
     *
     * @param ownerId the user who plays the human seats, or null for a guest
     */
    public Game createNewGame(List<PlayerInfo> playersInfo, UUID ownerId) {
        validatePlayers(playersInfo);
        return metricsService.timeGameCreation(() -> {
            Game game = new Game();
            for (PlayerInfo info : playersInfo) {
                Player player = new Player(info.getName(), info.getStartingChips(), info.isBot());
                player.setSeatPosition(game.getPlayers().size());
                if (!info.isBot()) {
                    player.setUserId(ownerId);
                }
                game.addPlayer(player);
            }
            game.placeButtonAndBlinds();
            playerStatisticsService.startSession(game.getPlayers());

            Game started = startHand(game);
            metricsService.recordGameStarted();
            logger.info("Created game {} with {} players", started.getId(), playersInfo.size());
            return started;
        });
    }

    @Transactional(readOnly = true)
    public Optional<Game> getGame(UUID gameId) {
        return gameRepository.findById(gameId);
    }

    /**
     * @param amount the player's total bet on this street for BET and RAISE; ignored otherwise
     */
    public Game playerAct(UUID gameId, UUID playerId, PlayerAction action, int amount) {
        Game game = findGame(gameId);
        Player player = findPlayer(game, playerId);
        checkCanAct(game, player);
        return act(game, player, action, amount);
    }

    public Game executeBotAction(UUID gameId, UUID botId) {
        Game game = findGame(gameId);
        Player bot = findPlayer(game, botId);
        if (!bot.isBot()) {
            throw new IllegalStateException("Player is not a bot");
        }
        checkCanAct(game, bot);

        long start = System.nanoTime();
        AdvancedBotAIService.BotDecision decision = botAIService.decide(game, bot);
        metricsService.recordBotDecisionTime(Duration.ofNanos(System.nanoTime() - start));
        logger.debug("Bot {} in game {}: {}", bot.getName(), gameId, decision);

        return act(game, bot, decision.action(), decision.amount());
    }

    public Game startNewHand(UUID gameId) {
        Game game = findGame(gameId);
        if (!game.isFinished()) {
            throw new IllegalStateException("The current hand is not finished yet");
        }
        game.getPlayers().removeIf(player -> player.getChips() <= 0);
        if (game.getPlayers().size() < MIN_PLAYERS) {
            throw new IllegalStateException("Not enough players with chips to continue");
        }
        game.resetForNewHand();
        return startHand(game);
    }

    // ---- Starting a hand ----

    private void validatePlayers(List<PlayerInfo> playersInfo) {
        if (playersInfo == null || playersInfo.size() < MIN_PLAYERS || playersInfo.size() > MAX_PLAYERS) {
            throw new IllegalArgumentException(
                    "Player count must be between " + MIN_PLAYERS + " and " + MAX_PLAYERS);
        }
        Set<String> names = new HashSet<>();
        for (PlayerInfo info : playersInfo) {
            if (!names.add(info.getName())) {
                throw new IllegalArgumentException("Two players have the same name: " + info.getName());
            }
        }
    }

    private Game startHand(Game newHand) {
        Deck deck = new Deck();
        for (int round = 0; round < 2; round++) {
            newHand.getPlayers().forEach(player -> player.addCardToHand(deck.drawCard()));
        }
        newHand.setDeck(deck.getCards());
        postBlinds(newHand);

        Game game = gameRepository.save(newHand);
        handHistoryService.startRecording(game);
        if (isBettingRoundComplete(game)) {
            // The blinds put everybody all-in who could still have bet
            completeBettingRound(game);
        }
        metricsService.recordActivity(game);
        notificationService.broadcastGameUpdate(game);
        return game;
    }

    private void postBlinds(Game game) {
        // The small blind seat is empty after an elimination: nobody posts it then
        game.getSmallBlindPlayer().ifPresent(player -> pay(game, player, game.getSmallBlind()));
        Player bigBlind = game.getBigBlindPlayer().orElseThrow();
        pay(game, bigBlind, game.getBigBlind());

        // Everybody owes the full big blind, even when its player could not pay it all
        game.setCurrentBet(game.getBigBlind());
        game.setLastRaiseAmount(game.getBigBlind());
        game.setMinRaiseAmount(game.getBigBlind());
        passTurnFrom(game, game.getPlayers().indexOf(bigBlind));
    }

    // ---- Player actions ----

    private void checkCanAct(Game game, Player player) {
        if (game.isFinished()) {
            throw new IllegalStateException("The hand is over");
        }
        if (player.isFolded()) {
            throw new IllegalStateException("Player has already folded");
        }
        if (player.isAllIn()) {
            throw new IllegalStateException("Player is all-in and cannot act");
        }
        Player current = game.getCurrentPlayer();
        if (current == null || !current.getId().equals(player.getId())) {
            throw new IllegalStateException("It is not this player's turn");
        }
    }

    private Game act(Game game, Player player, PlayerAction requested, int amount) {
        return metricsService.timeActionProcessing(() -> {
            GamePhase street = game.getPhase();
            int chipsBefore = player.getChips();
            PlayerAction action = perform(game, player, requested, amount);
            int paid = chipsBefore - player.getChips();
            player.setHasActed(true);

            logger.debug("Game {}: {} {} {}", game.getId(), player.getName(), action, paid);
            metricsService.recordPlayerAction(action, player.isBot());
            botAIService.recordOpponentAction(player.getId(), action);
            handHistoryService.recordAction(game.getId(), player, action, paid, street);
            PlayerActionMessageDto message = new PlayerActionMessageDto(player.getId(), player.getName(),
                    action.name(), paid, player.getChips(), player.getBetAmount());

            advance(game);

            Game saved = gameRepository.save(game);
            metricsService.recordActivity(saved);
            notificationService.broadcastPlayerAction(saved, message);
            return saved;
        });
    }

    /**
     * @return what the action amounts to: going all-in for less than the bet is a call, for example
     */
    private PlayerAction perform(Game game, Player player, PlayerAction action, int amount) {
        return switch (action) {
            case FOLD -> {
                player.fold();
                yield PlayerAction.FOLD;
            }
            case CHECK -> {
                if (player.getBetAmount() < game.getCurrentBet()) {
                    throw new IllegalStateException("Cannot check when facing a bet. Must call, raise, or fold.");
                }
                yield PlayerAction.CHECK;
            }
            case CALL -> call(game, player);
            case BET -> {
                if (game.getCurrentBet() > 0) {
                    throw new IllegalStateException("Cannot bet when there's already a bet. Use raise.");
                }
                if (amount < game.getBigBlind() && amount < player.getChips()) {
                    throw new IllegalArgumentException("Bet must be at least the big blind");
                }
                yield raiseTo(game, player, amount);
            }
            case RAISE -> raiseTo(game, player, amount);
            case ALL_IN -> raiseTo(game, player, player.getChips() + player.getBetAmount());
        };
    }

    private PlayerAction call(Game game, Player player) {
        int owed = game.getCurrentBet() - player.getBetAmount();
        if (owed <= 0) {
            return PlayerAction.CHECK;
        }
        pay(game, player, owed);
        return PlayerAction.CALL;
    }

    private PlayerAction raiseTo(Game game, Player player, int total) {
        int stack = player.getChips() + player.getBetAmount();
        int target = Math.min(total, stack);
        boolean allIn = target == stack;

        if (target <= game.getCurrentBet() && allIn) {
            return call(game, player);
        }
        int raise = target - game.getCurrentBet();
        if (raise < game.getMinRaiseAmount() && !allIn) {
            throw new IllegalArgumentException(
                    "Raise must be at least " + game.getMinRaiseAmount() + " more than current bet");
        }
        if (!game.isRaiseAllowed(player)) {
            throw new IllegalStateException("The last all-in was too small to reopen the betting. Call or fold.");
        }

        boolean firstBet = game.getCurrentBet() == 0;
        pay(game, player, target - player.getBetAmount());
        game.setCurrentBet(target);
        game.setLastRaiseAmount(raise);
        game.setLastAggressorId(player.getId());
        if (raise >= game.getMinRaiseAmount()) {
            game.setMinRaiseAmount(raise);
            game.getPlayers().stream()
                    .filter(other -> other != player && other.canAct())
                    .forEach(other -> other.setHasActed(false));
        }
        if (allIn) {
            return PlayerAction.ALL_IN;
        }
        return firstBet ? PlayerAction.BET : PlayerAction.RAISE;
    }

    private void pay(Game game, Player player, int amount) {
        game.addToPot(player.placeBet(amount));
    }

    // ---- Moving the hand forward ----

    private void advance(Game game) {
        List<Player> inHand = game.getPlayersStillInHand();
        if (inHand.size() == 1) {
            awardPotWithoutShowdown(game, inHand.getFirst());
        } else if (isBettingRoundComplete(game)) {
            completeBettingRound(game);
        } else {
            passTurnFrom(game, game.getCurrentPlayerIndex());
        }
    }

    private boolean isBettingRoundComplete(Game game) {
        List<Player> canAct = game.getPlayers().stream().filter(Player::canAct).toList();
        if (canAct.size() == 1) {
            // Nobody is left to bet against: this player only has to match what the others put in
            Player last = canAct.getFirst();
            return game.getPlayersStillInHand().stream()
                    .filter(other -> other != last)
                    .allMatch(other -> other.getBetAmount() <= last.getBetAmount());
        }
        return canAct.stream().noneMatch(player -> owesAction(game, player));
    }

    private boolean owesAction(Game game, Player player) {
        return !player.hasActed() || player.getBetAmount() < game.getCurrentBet();
    }

    /** Gives the turn to the next player clockwise who still has to act. */
    private void passTurnFrom(Game game, int index) {
        List<Player> players = game.getPlayers();
        IntStream.rangeClosed(1, players.size())
                .map(step -> (index + step) % players.size())
                .filter(next -> players.get(next).canAct() && owesAction(game, players.get(next)))
                .findFirst()
                .ifPresent(game::setCurrentPlayerIndex);
    }

    private void completeBettingRound(Game game) {
        game.getPlayers().forEach(Player::resetBetForNewRound);
        game.setCurrentBet(0);
        game.setMinRaiseAmount(game.getBigBlind());

        switch (game.getPhase()) {
            case PRE_FLOP -> dealStreet(game, GamePhase.FLOP, 3);
            case FLOP -> dealStreet(game, GamePhase.TURN, 1);
            case TURN -> dealStreet(game, GamePhase.RIVER, 1);
            case RIVER -> resolveShowdown(game);
            case SHOWDOWN, FINISHED -> throw new IllegalStateException("The hand is over");
        }
    }

    private void dealStreet(Game game, GamePhase street, int cards) {
        game.setPhase(street);
        game.setLastAggressorId(null);
        List<Card> deck = game.getDeck();
        if (!deck.isEmpty()) {
            deck.removeLast(); // burn card
        }
        for (int i = 0; i < cards && !deck.isEmpty(); i++) {
            game.addCommunityCard(deck.removeLast());
        }

        if (game.getPlayers().stream().filter(Player::canAct).count() > 1) {
            passTurnFrom(game, game.getDealerPosition());
        } else {
            completeBettingRound(game);
        }
    }

    // ---- Ending a hand ----

    private void awardPotWithoutShowdown(Game game, Player winner) {
        game.returnUncalledBet();
        finishHand(game, Map.of(winner.getId(), game.getCurrentPot()), winner, WON_WITHOUT_SHOWDOWN);
    }

    public ShowdownResult resolveShowdown(Game game) {
        game.returnUncalledBet();

        List<Player> shown = game.getShowdownOrder();
        Map<UUID, HandRanking> rankings = new HashMap<>();
        for (Player player : shown) {
            rankings.put(player.getId(), handEvaluator.evaluate(player.getHand(), game.getCommunityCards()));
        }

        Map<UUID, Integer> winnings = new HashMap<>();
        for (Pot pot : game.getPots()) {
            splitPot(game, pot, rankings, winnings);
        }

        List<Player> winners = shown.stream()
                .filter(player -> winnings.containsKey(player.getId()))
                .sorted(Comparator.comparing((Player player) -> winnings.get(player.getId())).reversed())
                .toList();
        Player mainWinner = winners.getFirst();
        HandRanking winningHand = rankings.get(mainWinner.getId());
        finishHand(game, winnings, mainWinner, winningHand.getDescription());
        metricsService.recordShowdown(winningHand.getHandType());

        ShowdownResult result = new ShowdownResult(
                winners.stream()
                        .map(player -> new WinnerInfo(player.getId(), player.getName(), winnings.get(player.getId()),
                                rankings.get(player.getId()).getDescription(), List.copyOf(player.getHand())))
                        .toList(),
                shown.stream()
                        .map(player -> new ShownHand(player.getId(), player.getName(), List.copyOf(player.getHand()),
                                rankings.get(player.getId()).getDescription()))
                        .toList(),
                winnings.values().stream().mapToInt(Integer::intValue).sum());
        notificationService.broadcastShowdown(game, result);
        return result;
    }

    private void splitPot(Game game, Pot pot, Map<UUID, HandRanking> rankings, Map<UUID, Integer> winnings) {
        List<Player> eligible = game.getPlayersLeftOfButton().stream()
                .filter(player -> pot.eligiblePlayerIds().contains(player.getId()))
                .toList();
        HandRanking best = eligible.stream()
                .map(player -> rankings.get(player.getId()))
                .max(Comparator.naturalOrder())
                .orElseThrow();
        List<Player> winners = eligible.stream()
                .filter(player -> rankings.get(player.getId()).compareTo(best) == 0)
                .toList();

        // Odd chips go to the winners closest to the left of the button, one each
        int share = pot.amount() / winners.size();
        int oddChips = pot.amount() % winners.size();
        for (int i = 0; i < winners.size(); i++) {
            winnings.merge(winners.get(i).getId(), share + (i < oddChips ? 1 : 0), Integer::sum);
        }
    }

    private void finishHand(Game game, Map<UUID, Integer> winnings, Player mainWinner, String description) {
        winnings.forEach((playerId, amount) -> findPlayer(game, playerId).addWinnings(amount));
        int pot = winnings.values().stream().mapToInt(Integer::intValue).sum();

        game.setCurrentPot(0);
        game.setPhase(GamePhase.SHOWDOWN);
        game.setFinished(true);
        game.setWinnerName(mainWinner.getName());
        game.setWinningHandDescription(description);
        game.getWinnerIds().clear();
        game.getWinnerIds().addAll(winnings.keySet());

        handHistoryService.finishRecording(game, winnings).ifPresent(hand -> {
            playerStatisticsService.recordHand(hand);
            metricsService.recordHandPlayed(pot, Duration.between(hand.getPlayedAt(), LocalDateTime.now()));
        });
        logger.debug("Game {}, hand {}: {} chips to {} ({})", game.getId(), game.getHandNumber(), pot,
                winnings.keySet().stream().map(id -> findPlayer(game, id).getName()).collect(joining(", ")),
                description);
    }

    // ---- Lookup ----

    private Game findGame(UUID gameId) {
        return gameRepository.findById(gameId)
                .orElseThrow(() -> new NoSuchElementException("Game not found: " + gameId));
    }

    private Player findPlayer(Game game, UUID playerId) {
        return game.findPlayer(playerId)
                .orElseThrow(() -> new NoSuchElementException("Player not found: " + playerId));
    }
}
