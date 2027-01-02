package com.truholdem.dto;

import java.util.UUID;

import com.truholdem.model.PlayerAction;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public class PlayerActionRequest {

    /** Only needed over WebSocket: over HTTP the player is part of the address. */
    private UUID playerId;

    @NotNull(message = "Action is required")
    private PlayerAction action;

    @Min(value = 0, message = "Amount cannot be negative")
    private int amount;

    public PlayerActionRequest() {
    }

    public PlayerActionRequest(UUID playerId, PlayerAction action, int amount) {
        this.playerId = playerId;
        this.action = action;
        this.amount = amount;
    }

    public UUID getPlayerId() {
        return playerId;
    }

    public void setPlayerId(UUID playerId) {
        this.playerId = playerId;
    }

    public PlayerAction getAction() {
        return action;
    }

    public void setAction(PlayerAction action) {
        this.action = action;
    }

    public int getAmount() {
        return amount;
    }

    public void setAmount(int amount) {
        this.amount = amount;
    }
}
