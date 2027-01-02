package com.truholdem.security;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.stereotype.Component;

/**
 * Authenticates STOMP sessions and keeps clients away from the broker's own destinations.
 *
 * <p>The token arrives in the {@code Authorization} header of the CONNECT frame. Guests connect
 * without one; a session with an invalid token is refused. An exception thrown here reaches the
 * client as an ERROR frame.
 */
@Component
public class WebSocketAuthInterceptor implements ChannelInterceptor {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtDecoder jwtDecoder;
    private final UserTokenConverter tokenConverter;

    public WebSocketAuthInterceptor(JwtDecoder jwtDecoder, UserTokenConverter tokenConverter) {
        this.jwtDecoder = jwtDecoder;
        this.tokenConverter = tokenConverter;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        StompCommand command = accessor == null ? null : accessor.getCommand();

        if (command == StompCommand.CONNECT || command == StompCommand.STOMP) {
            String header = accessor.getFirstNativeHeader("Authorization");
            if (header != null && header.startsWith(BEARER_PREFIX)) {
                accessor.setUser(tokenConverter.convert(jwtDecoder.decode(header.substring(BEARER_PREFIX.length()))));
            }
        } else if (command == StompCommand.SEND) {
            // The broker would deliver a message sent to /topic/** to every subscriber as if it came from the server
            requirePrefix(accessor.getDestination(), "/app/");
        } else if (command == StompCommand.SUBSCRIBE) {
            requirePrefix(accessor.getDestination(), "/topic/", "/user/", "/app/");
        }
        return message;
    }

    private static void requirePrefix(String destination, String... prefixes) {
        for (String prefix : prefixes) {
            if (destination != null && destination.startsWith(prefix)) {
                return;
            }
        }
        throw new AccessDeniedException("Destination not allowed: " + destination);
    }
}
