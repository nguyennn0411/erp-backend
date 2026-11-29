package com.company.erp.shared.ratelimit;

import java.time.Duration;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.company.erp.shared.config.ErpProperties;
import com.company.erp.shared.exceptions.ErpException;

/**
 * Fixed-window rate limiter backed by Redis (atomic INCR + EXPIRE via Lua). Shared across all API
 * instances, so limits hold when the API is scaled horizontally.
 */
@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    private static final DefaultRedisScript<Long> SCRIPT = new DefaultRedisScript<>(
            "local c = redis.call('INCR', KEYS[1]) "
                    + "if c == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end "
                    + "return c", Long.class);

    private final StringRedisTemplate redis;
    private final boolean enabled;

    public RateLimiter(StringRedisTemplate redis, ErpProperties properties) {
        this.redis = redis;
        this.enabled = properties.rateLimit() == null || properties.rateLimit().enabled();
    }

    /** @return true if the call is allowed */
    public boolean tryAcquire(String key, int limit, Duration window) {
        if (!enabled) {
            return true;
        }
        try {
            Long count = redis.execute(SCRIPT, List.of("rl:" + key), String.valueOf(window.toMillis()));
            return count == null || count <= limit;
        } catch (RuntimeException e) {
            // Fail open on Redis outage for general traffic, but log; authentication has a DB lockout as backstop.
            log.warn("Rate limiter unavailable: {}", e.getClass().getSimpleName());
            return true;
        }
    }

    public void acquireOrThrow(String key, int limit, Duration window) {
        if (!tryAcquire(key, limit, window)) {
            throw new ErpException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many requests, try again later");
        }
    }

    public void reset(String key) {
        try {
            redis.delete("rl:" + key);
        } catch (RuntimeException e) {
            log.warn("Rate limiter reset failed: {}", e.getClass().getSimpleName());
        }
    }
}
