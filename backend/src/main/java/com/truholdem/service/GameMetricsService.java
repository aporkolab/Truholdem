package com.truholdem.service;

import java.time.Duration;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.stereotype.Service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.truholdem.model.Game;
import com.truholdem.model.HandType;
import com.truholdem.model.PlayerAction;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * Metrics of the cash games. The dashboards and alerts in docker/ query them by name.
 */
@Service
public class GameMetricsService {

    /** Nobody closes a table, so a game counts as active until nothing has happened there for this long. */
    private static final Duration ACTIVE_WINDOW = Duration.ofMinutes(15);

    private final MeterRegistry meterRegistry;
    private final Cache<UUID, Integer> activeGames = Caffeine.newBuilder().expireAfterWrite(ACTIVE_WINDOW).build();

    private final Counter gamesStarted;
    private final Counter gamesCompleted;
    private final Counter handsPlayed;
    private final DistributionSummary potSize;
    private final Timer handDuration;
    private final Timer gameCreationTime;
    private final Timer actionProcessingTime;
    private final Timer botDecisionTime;

    public GameMetricsService(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
        this.gamesStarted = Counter.builder("truholdem.games.started")
                .description("Games created")
                .register(meterRegistry);
        this.gamesCompleted = Counter.builder("truholdem.games.completed")
                .description("Games that ended with one player holding all the chips")
                .register(meterRegistry);
        this.handsPlayed = Counter.builder("truholdem.hands.played")
                .description("Hands finished")
                .register(meterRegistry);
        this.potSize = DistributionSummary.builder("truholdem.pot.size")
                .description("Chips paid out per hand")
                .baseUnit("chips")
                .register(meterRegistry);
        this.handDuration = timer("truholdem.hand.duration", "Time from the deal to the payout");
        this.gameCreationTime = timer("truholdem.game.creation.time", "Time to create a game");
        this.actionProcessingTime = timer("truholdem.action.processing.time", "Time to process a player action");
        this.botDecisionTime = timer("truholdem.bot.decision.time", "Time a bot takes to decide");

        Gauge.builder("truholdem.games.active", this, GameMetricsService::countActiveGames)
                .description("Games with an action in the last 15 minutes")
                .register(meterRegistry);
        Gauge.builder("truholdem.players.active", this, GameMetricsService::countActivePlayers)
                .description("Players and bots in these games")
                .register(meterRegistry);
    }

    private Timer timer(String name, String description) {
        return Timer.builder(name).description(description).publishPercentileHistogram().register(meterRegistry);
    }

    public void recordGameStarted() {
        gamesStarted.increment();
    }

    /** To be called once after every change of a game. */
    public void recordActivity(Game game) {
        if (game.isOver()) {
            gamesCompleted.increment();
            activeGames.invalidate(game.getId());
        } else {
            activeGames.put(game.getId(), game.getPlayers().size());
        }
    }

    public void recordPlayerAction(PlayerAction action, boolean bot) {
        Counter.builder("truholdem.player.actions")
                .description("Actions of players and bots")
                .tag("action_type", action.name())
                .tag("is_bot", String.valueOf(bot))
                .register(meterRegistry)
                .increment();
    }

    public void recordHandPlayed(int pot, Duration duration) {
        handsPlayed.increment();
        potSize.record(pot);
        handDuration.record(duration);
    }

    public void recordShowdown(HandType winningHand) {
        Counter.builder("truholdem.showdowns")
                .description("Showdowns by the winning hand")
                .tag("hand_type", winningHand.name())
                .register(meterRegistry)
                .increment();
    }

    public void recordBotDecisionTime(Duration duration) {
        botDecisionTime.record(duration);
    }

    public <T> T timeGameCreation(Supplier<T> operation) {
        return gameCreationTime.record(operation);
    }

    public <T> T timeActionProcessing(Supplier<T> operation) {
        return actionProcessingTime.record(operation);
    }

    private int countActiveGames() {
        activeGames.cleanUp();
        return activeGames.asMap().size();
    }

    private int countActivePlayers() {
        activeGames.cleanUp();
        return activeGames.asMap().values().stream().mapToInt(Integer::intValue).sum();
    }
}
