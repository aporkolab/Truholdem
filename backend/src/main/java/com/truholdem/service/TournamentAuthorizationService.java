package com.truholdem.service;

import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import com.truholdem.model.User;

/**
 * Decides who may do what in a tournament. Admins may do everything.
 */
@Service
public class TournamentAuthorizationService {

    private final TournamentService tournamentService;

    public TournamentAuthorizationService(TournamentService tournamentService) {
        this.tournamentService = tournamentService;
    }

    /** For starting and pausing. */
    public void checkIsOrganizer(UUID tournamentId, User user) {
        if (!isAdmin(user)
                && !user.getId().equals(tournamentService.getTournament(tournamentId).getOrganizerId())) {
            throw new AccessDeniedException("Only the organizer of the tournament can do this");
        }
    }

    /** For registering and everything that costs a buy-in. */
    public void checkActsForThemselves(UUID playerId, User user) {
        if (!isAdmin(user) && !user.getId().equals(playerId)) {
            throw new AccessDeniedException("You can only do this for yourself");
        }
    }

    private static boolean isAdmin(User user) {
        return user.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
    }
}
