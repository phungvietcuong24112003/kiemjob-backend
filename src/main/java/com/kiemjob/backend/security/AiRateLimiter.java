package com.kiemjob.backend.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bộ giới hạn tần suất gọi AI (AI Rate Limiter) theo định danh người dùng (User ID / Email / IP).
 * - Ưu tiên sử dụng Redis String Atomic Counter (INCR + EXPIRE).
 * - Tự động fallback về in-memory ConcurrentHashMap nếu Redis chưa cấu hình hoặc mất kết nối (Fail-Open).
 */
@Slf4j
@Component
public class AiRateLimiter {

    @Value("${app.ai.rate-limit.max-requests-per-minute:10}")
    private int maxRequestsPerMinute;

    @Value("${app.ai.rate-limit.window-seconds:60}")
    private int windowSeconds;

    @Autowired(required = false)
    private StringRedisTemplate stringRedisTemplate;

    // Bộ nhớ đệm dự phòng (Fallback khi Redis không khả dụng)
    private final ConcurrentMap<String, RequestCounter> fallbackCounts = new ConcurrentHashMap<>();

    private record RequestCounter(long windowStartSecond, AtomicInteger count) {}

    public AiRateLimiter() {
    }

    public AiRateLimiter(int maxRequestsPerMinute, int windowSeconds) {
        this.maxRequestsPerMinute = maxRequestsPerMinute;
        this.windowSeconds = windowSeconds;
    }

    public AiRateLimiter(int maxRequestsPerMinute, int windowSeconds, StringRedisTemplate stringRedisTemplate) {
        this.maxRequestsPerMinute = maxRequestsPerMinute;
        this.windowSeconds = windowSeconds;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    /**
     * Thử lấy quyền gọi AI cho user. Trả về true nếu hợp lệ, false nếu vượt ngưỡng.
     */
    public boolean tryAcquire(String userIdentifier) {
        if (userIdentifier == null || userIdentifier.isBlank()) {
            userIdentifier = "anonymous";
        }

        String normalizedId = userIdentifier.trim().toLowerCase();
        long windowSize = Math.max(1, windowSeconds);

        // 1. Thử dùng Redis nếu có kết nối
        if (stringRedisTemplate != null) {
            String redisKey = "rl:ai:user:" + normalizedId;
            try {
                Long count = stringRedisTemplate.opsForValue().increment(redisKey);
                if (count != null && count == 1) {
                    stringRedisTemplate.expire(redisKey, windowSize, TimeUnit.SECONDS);
                }

                if (count != null) {
                    boolean allowed = count <= maxRequestsPerMinute;
                    if (!allowed) {
                        log.warn("AI Rate limit exceeded [Redis] for user: {} (Count: {}/{} in window {}s)",
                                normalizedId, count, maxRequestsPerMinute, windowSize);
                    }
                    return allowed;
                }
            } catch (Exception ex) {
                log.warn("[AiRateLimiter] Lỗi Redis ({}), chuyển sang fallback in-memory", ex.getMessage());
            }
        }

        // 2. Fallback in-memory
        long nowSecond = Instant.now().getEpochSecond();
        long currentWindow = nowSecond / windowSize;

        RequestCounter counter = fallbackCounts.compute(normalizedId, (k, existing) -> {
            if (existing == null || existing.windowStartSecond() != currentWindow) {
                return new RequestCounter(currentWindow, new AtomicInteger(1));
            }
            existing.count().incrementAndGet();
            return existing;
        });

        boolean allowed = counter.count().get() <= maxRequestsPerMinute;
        if (!allowed) {
            log.warn("AI Rate limit exceeded [Memory Fallback] for user: {} (Count: {}/{} in window {}s)",
                    normalizedId, counter.count().get(), maxRequestsPerMinute, windowSize);
        }

        if (fallbackCounts.size() > 5000) {
            fallbackCounts.entrySet().removeIf(e -> e.getValue().windowStartSecond() < currentWindow);
        }

        return allowed;
    }

    /**
     * Kiểm tra giới hạn tần suất. Nếu vượt quá, ném ResponseStatusException HTTP 429.
     */
    public void checkRateLimit(String userIdentifier) {
        if (!tryAcquire(userIdentifier)) {
            throw new ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    String.format("Bạn đã vượt quá giới hạn yêu cầu AI (%d lượt/%d giây). Vui lòng thử lại sau.",
                            maxRequestsPerMinute, windowSeconds)
            );
        }
    }

    /**
     * Reset bộ đếm của user (dùng khi test hoặc admin can thiệp).
     */
    public void reset(String userIdentifier) {
        if (userIdentifier != null) {
            String normalizedId = userIdentifier.trim().toLowerCase();
            if (stringRedisTemplate != null) {
                try {
                    stringRedisTemplate.delete("rl:ai:user:" + normalizedId);
                } catch (Exception ignored) {}
            }
            fallbackCounts.remove(normalizedId);
        }
    }

    public int getMaxRequestsPerMinute() {
        return maxRequestsPerMinute;
    }

    public int getWindowSeconds() {
        return windowSeconds;
    }
}


