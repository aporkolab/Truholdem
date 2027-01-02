package com.truholdem.dto;

import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * @param playerId the user to register; the logged-in user if missing
 * @param playerName the name shown in the tournament; the username if missing
 */
public record RegisterForTournamentRequest(
    UUID playerId,

    @Size(min = 2, max = 50, message = "Player name must be between 2 and 50 characters")
    String playerName
) {
}
