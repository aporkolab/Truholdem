package com.truholdem.config;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * How many requests one client may send. {@code rate-limit.enabled=false} turns the limits off.
 */
@Configuration
public class RateLimitConfig {

    public enum Limit {
        /** Guessing passwords and creating accounts. */
        LOGIN(10),
        GAME_CREATION(20),
        /** The web client plays the bots one request at a time, a fast table needs more than one per second. */
        STANDARD(300);

        private final int requestsPerMinute;

        Limit(int requestsPerMinute) {
            this.requestsPerMinute = requestsPerMinute;
        }

        public Bucket newBucket() {
            return Bucket.builder()
                    .addLimit(Bandwidth.builder()
                            .capacity(requestsPerMinute)
                            .refillGreedy(requestsPerMinute, Duration.ofMinutes(1))
                            .build())
                    .build();
        }
    }
}
