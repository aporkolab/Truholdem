package com.truholdem.service;

import com.truholdem.config.AppProperties;
import com.truholdem.exception.TokenRefreshException;
import com.truholdem.model.RefreshToken;
import com.truholdem.model.User;
import com.truholdem.repository.RefreshTokenRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
@Transactional
public class RefreshTokenService {

    /** A user may be logged in on this many devices at once; the next login ends the oldest session. */
    static final int MAX_SESSIONS = 5;

    private static final Logger logger = LoggerFactory.getLogger(RefreshTokenService.class);

    private final RefreshTokenRepository refreshTokenRepository;
    private final AppProperties properties;

    public RefreshTokenService(RefreshTokenRepository refreshTokenRepository, AppProperties properties) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public Optional<RefreshToken> findByToken(String token) {
        return refreshTokenRepository.findByToken(token);
    }

    public RefreshToken createRefreshToken(User user) {
        endOldestSessions(user);

        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setUser(user);
        refreshToken.setExpiryDate(Instant.now().plus(properties.jwt().refreshExpiration()));
        refreshToken.setToken(UUID.randomUUID().toString());
        return refreshTokenRepository.save(refreshToken);
    }

    private void endOldestSessions(User user) {
        var sessions = refreshTokenRepository.findByUser(user);
        sessions.stream()
                .sorted(Comparator.comparing(RefreshToken::getCreatedAt))
                .limit(Math.max(0, sessions.size() - MAX_SESSIONS + 1))
                .forEach(refreshTokenRepository::delete);
    }

    @Transactional(readOnly = true)
    public RefreshToken verifyExpiration(RefreshToken token) {
        if (token.isExpired()) {
            throw new TokenRefreshException("The session has expired, please log in again");
        }
        return token;
    }

    public void deleteByUser(User user) {
        refreshTokenRepository.deleteByUser(user);
    }

    /** Ends one session. Does nothing when the token is unknown or belongs to somebody else. */
    public void deleteByToken(User user, String token) {
        refreshTokenRepository.findByToken(token)
                .filter(stored -> stored.getUser().equals(user))
                .ifPresent(refreshTokenRepository::delete);
    }

    @Scheduled(fixedRate = 1, timeUnit = TimeUnit.HOURS)
    public void deleteExpiredTokens() {
        int deleted = refreshTokenRepository.deleteExpiredTokens(Instant.now());
        if (deleted > 0) {
            logger.info("Deleted {} expired refresh tokens", deleted);
        }
    }
}
