package com.kiemjob.backend.config.redis;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.stereotype.Component;

/**
 * Xử lý ngoại lệ trong tầng Spring Cache.
 * Triết lý Fail-Open: Nếu Redis gặp sự cố hoặc timeout, chỉ ghi log cảnh báo và bỏ qua,
 * cho phép ứng dụng truy vấn trực tiếp vào PostgreSQL mà không gây sập hay trả lỗi 500.
 */
@Slf4j
@Component
public class RedisCacheErrorHandler implements CacheErrorHandler {

    @Override
    public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
        log.warn("[Redis Cache Error] Không thể đọc cache '{}' với key '{}': {}. Fallback về Database.",
                cache != null ? cache.getName() : "unknown", key, exception.getMessage());
    }

    @Override
    public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
        log.warn("[Redis Cache Error] Không thể ghi cache '{}' với key '{}': {}",
                cache != null ? cache.getName() : "unknown", key, exception.getMessage());
    }

    @Override
    public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
        log.warn("[Redis Cache Error] Không thể xóa cache '{}' với key '{}': {}",
                cache != null ? cache.getName() : "unknown", key, exception.getMessage());
    }

    @Override
    public void handleCacheClearError(RuntimeException exception, Cache cache) {
        log.warn("[Redis Cache Error] Không thể dọn sạch cache '{}': {}",
                cache != null ? cache.getName() : "unknown", exception.getMessage());
    }
}
