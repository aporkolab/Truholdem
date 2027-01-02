package com.truholdem.dto;

/**
 * @param refreshToken the session to end; every session of the user ends when it is missing
 */
public record LogoutRequest(String refreshToken) {
}
