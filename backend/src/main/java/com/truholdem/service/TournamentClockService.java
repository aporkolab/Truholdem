package com.truholdem.service;

import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.truholdem.model.Tournament;
import com.truholdem.repository.TournamentRepository;

/**
 * Raises the blinds of the running tournaments. The clock is in the database and not in timers of this
 * process, so it survives a restart and several nodes can share it.
 */
@Service
public class TournamentClockService {

    private static final Logger log = LoggerFactory.getLogger(TournamentClockService.class);

    private final TournamentRepository tournamentRepository;
    private final TournamentService tournamentService;

    public TournamentClockService(TournamentRepository tournamentRepository, TournamentService tournamentService) {
        this.tournamentRepository = tournamentRepository;
        this.tournamentService = tournamentService;
    }

    @Scheduled(initialDelay = 5, fixedDelay = 5, timeUnit = TimeUnit.SECONDS)
    public void advanceDueLevels() {
        tournamentRepository.findRunningTournaments().stream()
                .filter(Tournament::shouldAdvanceLevel)
                .forEach(this::advanceLevel);
    }

    private void advanceLevel(Tournament tournament) {
        try {
            tournamentService.advanceLevelIfDue(tournament.getId());
        } catch (OptimisticLockingFailureException e) {
            // Somebody else changed the tournament in the meantime, maybe the clock of another node
            log.debug("Tournament {} is tried again in the next round", tournament.getId());
        } catch (RuntimeException e) {
            log.error("Could not advance the level of tournament {}", tournament.getId(), e);
        }
    }
}
