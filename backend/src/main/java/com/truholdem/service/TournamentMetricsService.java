package com.truholdem.service;

import java.time.Duration;
import java.util.Locale;
import java.util.function.ToDoubleFunction;

import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;

import com.truholdem.domain.event.TournamentCompleted;
import com.truholdem.domain.event.TournamentCreated;
import com.truholdem.domain.event.TournamentPlayerEliminated;
import com.truholdem.model.RegistrationStatus;
import com.truholdem.repository.TournamentRegistrationRepository;
import com.truholdem.repository.TournamentRepository;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * Metrics of the tournaments. The gauges are read from the database, so every node reports the same.
 */
@Service
public class TournamentMetricsService {

    private final MeterRegistry meterRegistry;
    private final Counter completed;
    private final Timer duration;

    public TournamentMetricsService(MeterRegistry meterRegistry,
                                    TournamentRepository tournamentRepository,
                                    TournamentRegistrationRepository registrationRepository) {
        this.meterRegistry = meterRegistry;
        this.completed = Counter.builder("truholdem.tournaments.completed")
                .description("Tournaments that ended with a winner")
                .register(meterRegistry);
        this.duration = Timer.builder("truholdem.tournament.duration")
                .description("Time from the start of a tournament to its end")
                .publishPercentileHistogram()
                .minimumExpectedValue(Duration.ofMinutes(1))
                .maximumExpectedValue(Duration.ofHours(12))
                .register(meterRegistry);

        gauge("truholdem.tournaments.active", "Running tournaments",
                tournamentRepository, TournamentRepository::countActiveTournaments);
        gauge("truholdem.tournament.players.registered", "Players who wait for a tournament to start",
                registrationRepository, registrations -> registrations.countByStatus(RegistrationStatus.REGISTERED));
        gauge("truholdem.tournament.players.remaining", "Players who are still in a running tournament",
                registrationRepository, registrations -> registrations.countByStatus(RegistrationStatus.PLAYING));
    }

    private <T> void gauge(String name, String description, T source, ToDoubleFunction<T> value) {
        Gauge.builder(name, source, value).description(description).register(meterRegistry);
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onCreated(TournamentCreated event) {
        meterRegistry.counter("truholdem.tournaments.created",
                "tournament_type", event.getTournamentType().name().toLowerCase(Locale.ROOT)).increment();
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onPlayerEliminated(TournamentPlayerEliminated event) {
        int position = event.getFinishPosition();
        // One time series per place would be too many
        meterRegistry.counter("truholdem.tournament.eliminations",
                "finish_position", position <= 10 ? String.valueOf(position) : "11+").increment();
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onCompleted(TournamentCompleted event) {
        completed.increment();
        duration.record(event.getDuration());
    }
}
