package dev.apihub.gateway;

import java.time.*;
import java.util.List;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

@Service
public class Limits {
    private static final DefaultRedisScript<Long> RESERVE = new DefaultRedisScript<>("""
            local minute = tonumber(redis.call('GET', KEYS[1]) or '0')
            local month = tonumber(redis.call('GET', KEYS[2]) or '0')
            if month >= tonumber(ARGV[2]) then return tonumber(ARGV[4]) end
            if minute >= tonumber(ARGV[1]) then return tonumber(ARGV[3]) end
            if redis.call('INCR', KEYS[1]) == 1 then redis.call('EXPIRE', KEYS[1], ARGV[3] + 5) end
            if redis.call('INCR', KEYS[2]) == 1 then redis.call('EXPIRE', KEYS[2], ARGV[4] + 5) end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;

    Limits(StringRedisTemplate redis) {
        this.redis = redis;
    }

    long reserve(long subscription, int perMinute, int quota) {
        Instant now = Instant.now();
        long second = now.getEpochSecond();
        YearMonth month = YearMonth.from(now.atOffset(ZoneOffset.UTC));
        long reset = month.plusMonths(1).atDay(1).atStartOfDay().toEpochSecond(ZoneOffset.UTC);
        String prefix = prefix(subscription);
        Long retry = redis.execute(RESERVE, List.of(prefix + ":minute:" + second / 60, monthKey(subscription, month)),
                Integer.toString(perMinute), Integer.toString(quota), Long.toString(60 - second % 60),
                Long.toString(reset - second));
        if (retry == null) throw new org.springframework.dao.DataAccessResourceFailureException("Redis result unavailable");
        return retry;
    }

    public long remaining(long subscription, int quota) {
        String used = redis.opsForValue().get(monthKey(subscription, YearMonth.now(ZoneOffset.UTC)));
        return used == null ? quota : Math.max(0, quota - Long.parseLong(used));
    }

    private static String monthKey(long subscription, YearMonth month) {
        return prefix(subscription) + ":month:" + month;
    }

    private static String prefix(long subscription) {
        return "apihub:{" + subscription + "}";
    }
}
