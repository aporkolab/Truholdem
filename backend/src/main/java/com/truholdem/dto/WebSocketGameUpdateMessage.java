package com.truholdem.dto;

import com.truholdem.model.GameUpdateType;

/**
 * What the subscribers of a game get after every change. It always has the whole state, so a client
 * that missed a message only needs the next one.
 *
 * @param payload details of the change, or null
 */
public record WebSocketGameUpdateMessage(
        GameUpdateType type,
        GameResponse game,
        Object payload,
        String message) {
}
