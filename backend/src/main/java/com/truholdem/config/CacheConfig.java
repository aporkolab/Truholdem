package com.truholdem.config;

import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Configuration;

/**
 * Turns on caching. The cache manager comes from the {@code spring.cache.*} settings: an in-memory
 * cache with a short lifetime, because only the leaderboards are cached.
 */
@Configuration
@EnableCaching
public class CacheConfig {

    public static final String LEADERBOARD = "leaderboard";
}
