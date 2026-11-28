package com.kiemjob.backend.controller;

import com.kiemjob.backend.service.redis.RedisService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Controller kiểm thử Redis chỉ bật trên môi trường dev, local, test.
 * Không kích hoạt trên production.
 */
@RestController
@Profile({"dev", "local", "test"})
@RequestMapping("/api/dev/redis")
@RequiredArgsConstructor
public class DevRedisTestController {

    private final RedisService redisService;
    private final StringRedisTemplate stringRedisTemplate;

    @GetMapping("/ping")
    public ResponseEntity<Map<String, Object>> ping() {
        try {
            String pingResult = stringRedisTemplate.execute(RedisConnection::ping);
            return ResponseEntity.ok(Map.of(
                    "status", "SUCCESS",
                    "ping", pingResult != null ? pingResult : "UNKNOWN",
                    "message", "Kết nối Redis hoạt động tốt!"
            ));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of(
                    "status", "ERROR",
                    "error", e.getMessage(),
                    "message", "Không thể kết nối tới Redis Server"
            ));
        }
    }

    @PostMapping("/set")
    public ResponseEntity<Map<String, Object>> set(
            @RequestParam String key,
            @RequestParam String value,
            @RequestParam(defaultValue = "60") long ttlSeconds
    ) {
        boolean ok = redisService.setString(key, value, ttlSeconds, TimeUnit.SECONDS);
        return ResponseEntity.ok(Map.of(
                "status", ok ? "SUCCESS" : "FAILED",
                "key", key,
                "value", value,
                "ttlSeconds", ttlSeconds
        ));
    }

    @GetMapping("/get")
    public ResponseEntity<Map<String, Object>> get(@RequestParam String key) {
        String value = redisService.getString(key);
        Long ttl = redisService.getExpire(key, TimeUnit.SECONDS);
        return ResponseEntity.ok(Map.of(
                "key", key,
                "value", value != null ? value : "null",
                "exists", value != null,
                "ttlSeconds", ttl != null ? ttl : -1
        ));
    }

    @DeleteMapping("/delete")
    public ResponseEntity<Map<String, Object>> delete(@RequestParam String key) {
        boolean deleted = redisService.delete(key);
        return ResponseEntity.ok(Map.of(
                "key", key,
                "deleted", deleted
        ));
    }
}
