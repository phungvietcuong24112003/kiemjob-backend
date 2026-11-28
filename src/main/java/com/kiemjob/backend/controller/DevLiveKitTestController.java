package com.kiemjob.backend.controller;

import com.kiemjob.backend.service.LiveKitTokenService;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/dev/livekit")
@Profile({"dev", "local", "test"})
public class DevLiveKitTestController {

    private final LiveKitTokenService liveKitTokenService;

    public DevLiveKitTestController(LiveKitTokenService liveKitTokenService) {
        this.liveKitTokenService = liveKitTokenService;
    }

    /**
     * Endpoint cấp token thử nghiệm LiveKit chỉ dành cho môi trường Development (Giai đoạn 1).
     */
    @GetMapping("/test-token")
    public ResponseEntity<Map<String, Object>> getTestToken(
            @RequestParam(defaultValue = "kiemjob-demo-room") String room,
            @RequestParam(defaultValue = "user-1") String identity,
            @RequestParam(defaultValue = "Thành viên thử nghiệm") String name
    ) {
        String token = liveKitTokenService.createAccessToken(room, identity, name);

        return ResponseEntity.ok(Map.of(
                "token", token,
                "livekitUrl", liveKitTokenService.getLivekitUrl(),
                "room", room,
                "identity", identity,
                "isConfigured", liveKitTokenService.isConfigured()
        ));
    }
}
