package com.kiemjob.backend.service.redis;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Service tiện ích tương tác với Redis.
 * Tất cả các thao tác đều được bọc trong try-catch để đảm bảo không throw uncaught exceptions
 * ra ngoài tầng nghiệp vụ nếu Redis tạm thời mất kết nối.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RedisService {

    private final RedisTemplate<String, Object> redisTemplate;
    private final StringRedisTemplate stringRedisTemplate;

    public boolean set(String key, Object value) {
        try {
            redisTemplate.opsForValue().set(key, value);
            return true;
        } catch (Exception e) {
            log.warn("[RedisService] Lỗi set key '{}': {}", key, e.getMessage());
            return false;
        }
    }

    public boolean set(String key, Object value, long timeout, TimeUnit unit) {
        try {
            redisTemplate.opsForValue().set(key, value, timeout, unit);
            return true;
        } catch (Exception e) {
            log.warn("[RedisService] Lỗi set key '{}' với TTL: {}", key, e.getMessage());
            return false;
        }
    }

    public Object get(String key) {
        try {
            return redisTemplate.opsForValue().get(key);
        } catch (Exception e) {
            log.warn("[RedisService] Lỗi get key '{}': {}", key, e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public <T> T get(String key, Class<T> clazz) {
        try {
            Object val = redisTemplate.opsForValue().get(key);
            if (val == null) return null;
            if (clazz.isInstance(val)) {
                return (T) val;
            }
            return null;
        } catch (Exception e) {
            log.warn("[RedisService] Lỗi get key '{}' dạng {}: {}", key, clazz.getSimpleName(), e.getMessage());
            return null;
        }
    }

    public boolean delete(String key) {
        try {
            return Boolean.TRUE.equals(redisTemplate.delete(key));
        } catch (Exception e) {
            log.warn("[RedisService] Lỗi delete key '{}': {}", key, e.getMessage());
            return false;
        }
    }

    public long delete(Collection<String> keys) {
        try {
            Long count = redisTemplate.delete(keys);
            return count != null ? count : 0;
        } catch (Exception e) {
            log.warn("[RedisService] Lỗi delete keys: {}", e.getMessage());
            return 0;
        }
    }

    public boolean hasKey(String key) {
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(key));
        } catch (Exception e) {
            log.warn("[RedisService] Lỗi check hasKey '{}': {}", key, e.getMessage());
            return false;
        }
    }

    public boolean expire(String key, long timeout, TimeUnit unit) {
        try {
            return Boolean.TRUE.equals(redisTemplate.expire(key, timeout, unit));
        } catch (Exception e) {
            log.warn("[RedisService] Lỗi expire key '{}': {}", key, e.getMessage());
            return false;
        }
    }

    public Long getExpire(String key, TimeUnit unit) {
        try {
            return redisTemplate.getExpire(key, unit);
        } catch (Exception e) {
            log.warn("[RedisService] Lỗi getExpire key '{}': {}", key, e.getMessage());
            return null;
        }
    }

    // ── String & Counter Utilities (Rate Limiting, Attempts) ──────

    public Long increment(String key, long delta) {
        try {
            return stringRedisTemplate.opsForValue().increment(key, delta);
        } catch (Exception e) {
            log.warn("[RedisService] Lỗi increment key '{}': {}", key, e.getMessage());
            return null;
        }
    }

    public Long increment(String key) {
        return increment(key, 1);
    }

    public String getString(String key) {
        try {
            return stringRedisTemplate.opsForValue().get(key);
        } catch (Exception e) {
            log.warn("[RedisService] Lỗi getString key '{}': {}", key, e.getMessage());
            return null;
        }
    }

    public boolean setString(String key, String value, long timeout, TimeUnit unit) {
        try {
            stringRedisTemplate.opsForValue().set(key, value, timeout, unit);
            return true;
        } catch (Exception e) {
            log.warn("[RedisService] Lỗi setString key '{}': {}", key, e.getMessage());
            return false;
        }
    }

    public Set<String> keys(String pattern) {
        try {
            return stringRedisTemplate.keys(pattern);
        } catch (Exception e) {
            log.warn("[RedisService] Lỗi tìm keys pattern '{}': {}", pattern, e.getMessage());
            return Collections.emptySet();
        }
    }
}
