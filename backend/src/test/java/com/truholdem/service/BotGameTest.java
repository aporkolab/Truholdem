package com.truholdem.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.truholdem.model.Game;
import com.truholdem.model.Player;
import com.truholdem.model.PlayerInfo;
import com.truholdem.model.Pot;
import com.truholdem.repository.GameRepository;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/** The game service refuses every illegal move, so a bot that tries one fails the test. */
@DisplayName("Bots playing whole games")
class BotGameTest {

    private static final int GAMES = 100;
    private static final int MAX_HANDS_PER_GAME = 15;
    private static final int MAX_ACTIONS_PER_HAND = 200;

    private final GameRepository gameRepository = mock(GameRepository.class);
    private final Random random = new Random();
    private PokerGameService pokerGameService;
    private Game game;

    @BeforeEach
    void setUp() {
        HandEvaluator handEvaluator = new HandEvaluator();
        pokerGameService = new PokerGameService(gameRepository, handEvaluator, mock(HandHistoryService.class),
                mock(PlayerStatisticsService.class), mock(GameNotificationService.class),
                new AdvancedBotAIService(handEvaluator), new GameMetricsService(new SimpleMeterRegistry()));

        when(gameRepository.save(any())).thenAnswer(call -> {
            game = call.getArgument(0);
            if (game.getId() == null) {
                game.setId(UUID.randomUUID());
                game.getPlayers().forEach(player -> player.setId(UUID.randomUUID()));
            }
            return game;
        });
        when(gameRepository.findById(any())).thenAnswer(_ -> Optional.of(game));
    }

    @Test
    @DisplayName("They only make legal moves and no chip gets lost or appears")
    void playByTheRules() {
        for (int i = 0; i < GAMES; i++) {
            List<PlayerInfo> bots = IntStream.range(0, random.nextInt(2, 11))
                    .mapToObj(seat -> new PlayerInfo("Bot" + random.nextInt(100) + "-" + seat, randomStack(), true))
                    .toList();
            int chips = bots.stream().mapToInt(PlayerInfo::getStartingChips).sum();

            pokerGameService.createNewGame(bots);
            playHand(chips);
            for (int hand = 1; hand < MAX_HANDS_PER_GAME && !game.isOver(); hand++) {
                pokerGameService.startNewHand(game.getId());
                playHand(chips);
            }
        }
    }

    /** Many short stacks, because all-ins are where the rules get difficult. */
    private int randomStack() {
        return random.nextBoolean() ? random.nextInt(1, 100) : random.nextInt(100, 3000);
    }

    private void playHand(int chips) {
        checkChips(chips);
        for (int actions = 0; !game.isFinished(); actions++) {
            assertThat(actions).as("actions in one hand").isLessThan(MAX_ACTIONS_PER_HAND);
            pokerGameService.executeBotAction(game.getId(), game.getCurrentPlayer().getId());
            checkChips(chips);
        }
        assertThat(game.getWinnerIds()).isNotEmpty();
    }

    private void checkChips(int chips) {
        assertThat(game.getPlayers()).extracting(Player::getChips).allMatch(stack -> stack >= 0);
        assertThat(game.getPlayers().stream().mapToInt(Player::getChips).sum() + game.getCurrentPot())
                .isEqualTo(chips);
        assertThat(game.getPots().stream().mapToInt(Pot::amount).sum()).isEqualTo(game.getCurrentPot());
    }
}
