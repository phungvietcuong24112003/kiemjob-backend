package com.kiemjob.backend.service.ai.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.dto.application.ApplicationAiScoreResponse;
import com.kiemjob.backend.service.redis.RedisService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bộ nhớ đệm lưu kết quả chấm điểm AI của hồ sơ ứng tuyển.
 * - Ưu tiên Redis cache (TTL 24h) để chia sẻ giữa các instance và sống qua restart.
 * - Tự động fallback sang In-Memory ConcurrentHashMap nếu Redis offline.
 * - Giới hạn in-memory tối đa 5,000 mục.
 * - Chỉ cache kết quả chấm thành công (SUCCESS).
 */
@Slf4j
@Component
public class ApplicationAiScoreCache {

    private static final int MAX_ENTRIES = 5000;
    private static final long TTL_MILLIS = 24L * 60 * 60 * 1000; // 24 giờ
    private static final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    private final RedisService redisService;

    @Autowired
    public ApplicationAiScoreCache(@Autowired(required = false) RedisService redisService) {
        this.redisService = redisService;
    }

    public ApplicationAiScoreCache() {
        this(null);
    }

    private static class CacheEntry {
        final ApplicationAiScoreResponse data;
        final long expiresAt;
        volatile long lastAccessedAt;

        CacheEntry(ApplicationAiScoreResponse data, long ttlMillis) {
            this.data = data;
            long now = System.currentTimeMillis();
            this.expiresAt = now + ttlMillis;
            this.lastAccessedAt = now;
        }

        boolean isExpired() {
            return System.currentTimeMillis() > expiresAt;
        }
    }

    private final ConcurrentHashMap<String, CacheEntry> map = new ConcurrentHashMap<>();
    private final AtomicInteger cleanupCounter = new AtomicInteger(0);

    /**
     * Lấy kết quả từ cache theo cacheKey.
     * @return Optional chứa kết quả đã đánh dấu cached=true, hoặc empty nếu không có/hết hạn.
     */
    public Optional<ApplicationAiScoreResponse> get(String cacheKey) {
        if (cacheKey == null || cacheKey.isBlank()) {
            return Optional.empty();
        }

        // 1. Thử lấy từ Redis
        if (redisService != null) {
            String redisKey = "ai:score:" + cacheKey;
            try {
                Object cachedObj = redisService.get(redisKey);
                if (cachedObj instanceof ApplicationAiScoreResponse cachedResponse) {
                    return Optional.of(copyWithCachedTrue(cachedResponse));
                } else if (cachedObj instanceof Map<?, ?> mapData) {
                    ApplicationAiScoreResponse res = objectMapper.convertValue(mapData, ApplicationAiScoreResponse.class);
                    return Optional.of(copyWithCachedTrue(res));
                }
            } catch (Exception e) {
                log.warn("[ApplicationAiScoreCache] Lỗi đọc Redis cho key '{}': {}", redisKey, e.getMessage());
            }
        }

        // 2. Fallback sang local map
        CacheEntry entry = map.get(cacheKey);
        if (entry == null) {
            return Optional.empty();
        }

        if (entry.isExpired()) {
            map.remove(cacheKey);
            return Optional.empty();
        }

        entry.lastAccessedAt = System.currentTimeMillis();
        return Optional.of(copyWithCachedTrue(entry.data));
    }

    /**
     * Lưu kết quả vào cache. CHỈ cache kết quả SUCCESS.
     */
    public void put(String cacheKey, ApplicationAiScoreResponse response) {
        if (cacheKey == null || cacheKey.isBlank() || response == null) {
            return;
        }

        if (!"SUCCESS".equalsIgnoreCase(response.getStatus())) {
            return;
        }

        // 1. Lưu vào Redis với TTL 24h
        if (redisService != null) {
            String redisKey = "ai:score:" + cacheKey;
            try {
                redisService.set(redisKey, response, 24, TimeUnit.HOURS);
                log.debug("Đã lưu kết quả chấm điểm AI vào Redis: {}", redisKey);
            } catch (Exception e) {
                log.warn("[ApplicationAiScoreCache] Lỗi ghi Redis cho key '{}': {}", redisKey, e.getMessage());
            }
        }

        // 2. Lưu vào in-memory map làm fallback
        if (map.size() >= MAX_ENTRIES || cleanupCounter.incrementAndGet() % 500 == 0) {
            evictExpiredOrOldest();
        }

        map.put(cacheKey, new CacheEntry(response, TTL_MILLIS));
        log.debug("Đã lưu kết quả chấm điểm AI vào cache với key: {}", cacheKey);
    }

    /**
     * Xóa cache theo key (ví dụ khi cần ép chấm lại).
     */
    public void invalidate(String cacheKey) {
        if (cacheKey != null) {
            if (redisService != null) {
                redisService.delete("ai:score:" + cacheKey);
            }
            map.remove(cacheKey);
        }
    }

    /**
     * Dọn sạch toàn bộ cache (hỗ trợ test).
     */
    public void clear() {
        if (redisService != null) {
            try {
                Set<String> keys = redisService.keys("ai:score:*");
                if (keys != null && !keys.isEmpty()) {
                    redisService.delete(keys);
                }
            } catch (Exception e) {
                log.warn("[ApplicationAiScoreCache] Lỗi clear keys từ Redis: {}", e.getMessage());
            }
        }
        map.clear();
    }

    public int size() {
        return map.size();
    }

    private ApplicationAiScoreResponse copyWithCachedTrue(ApplicationAiScoreResponse original) {
        if (original == null) return null;
        return ApplicationAiScoreResponse.builder()
                .applicationId(original.getApplicationId())
                .status(original.getStatus())
                .overallScore(original.getOverallScore())
                .skillScore(original.getSkillScore())
                .experienceScore(original.getExperienceScore())
                .educationScore(original.getEducationScore())
                .matchedSkills(original.getMatchedSkills() != null ? new ArrayList<>(original.getMatchedSkills()) : null)
                .missingSkills(original.getMissingSkills() != null ? new ArrayList<>(original.getMissingSkills()) : null)
                .strengths(original.getStrengths() != null ? new ArrayList<>(original.getStrengths()) : null)
                .gaps(original.getGaps() != null ? new ArrayList<>(original.getGaps()) : null)
                .summary(original.getSummary())
                .model(original.getModel())
                .promptVersion(original.getPromptVersion())
                .scoredAt(original.getScoredAt())
                .cached(true)
                .build();
    }

    private synchronized void evictExpiredOrOldest() {
        long now = System.currentTimeMillis();
        // 1. Xóa các mục đã hết hạn
        map.entrySet().removeIf(entry -> entry.getValue().isExpired());

        // 2. Nếu vẫn vượt quá MAX_ENTRIES, xóa 20% mục có thời gian truy cập cũ nhất
        if (map.size() >= MAX_ENTRIES) {
            List<Map.Entry<String, CacheEntry>> entries = new ArrayList<>(map.entrySet());
            entries.sort(Comparator.comparingLong(e -> e.getValue().lastAccessedAt));

            int toRemove = Math.max(1, map.size() / 5);
            for (int i = 0; i < toRemove && i < entries.size(); i++) {
                map.remove(entries.get(i).getKey());
            }
            log.info("Đã dọn dẹp {} mục cũ khỏi ApplicationAiScoreCache. Kích thước hiện tại: {}", toRemove, map.size());
        }
    }
}

