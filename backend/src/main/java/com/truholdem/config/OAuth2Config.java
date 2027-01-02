package com.truholdem.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

/**
 * Tells which OAuth2 providers have credentials. Both are optional.
 */
@Configuration
public class OAuth2Config {

    private final boolean googleConfigured;
    private final boolean githubConfigured;

    public OAuth2Config(
            @Value("${spring.security.oauth2.client.registration.google.client-id:}") String googleClientId,
            @Value("${spring.security.oauth2.client.registration.github.client-id:}") String githubClientId) {
        this.googleConfigured = !googleClientId.isBlank();
        this.githubConfigured = !githubClientId.isBlank();
    }

    public boolean isGoogleConfigured() {
        return googleConfigured;
    }

    public boolean isGithubConfigured() {
        return githubConfigured;
    }

    public boolean isAnyOAuthConfigured() {
        return googleConfigured || githubConfigured;
    }
}
