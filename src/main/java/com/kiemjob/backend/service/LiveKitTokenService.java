package com.kiemjob.backend.service;

import io.livekit.server.AccessToken;
import io.livekit.server.CanPublish;
import io.livekit.server.CanPublishData;
import io.livekit.server.CanSubscribe;
import io.livekit.server.RoomJoin;
import io.livekit.server.RoomName;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class LiveKitTokenService {

    private static final Logger log = LoggerFactory.getLogger(LiveKitTokenService.class);

    @Value("${livekit.api-key:APIuML5TE6qzaSv}")
    private String apiKey;

    @Value("${livekit.api-secret:nHqWSl3C5UI6oEhtN5gUA4OoN1vpu8QeueHQfXDSPPoB}")
    private String apiSecret;

    @Value("${livekit.url:wss://kiemjob-oh85l92d.livekit.cloud}")
    private String livekitUrl;

    @PostConstruct
    public void init() {
        String maskedKey = (apiKey != null && apiKey.length() > 4) ? apiKey.substring(0, 4) + "***" : apiKey;
        log.info("[LiveKitTokenService] Khởi tạo cấu hình: url={}, apiKey={}", livekitUrl, maskedKey);
    }

    public String getLivekitUrl() {
        return livekitUrl;
    }

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank() && !apiKey.equals("devkey")
                && apiSecret != null && !apiSecret.isBlank() && !apiSecret.equals("secret");
    }

    /**
     * Tạo Access Token tham gia phòng LiveKit bằng LiveKit Server SDK chính thức.
     *
     * @param roomName Tên phòng
     * @param participantIdentity Định danh duy nhất (dùng account.id)
     * @param participantName Tên hiển thị của người tham gia
     * @return JWT Token của LiveKit
     */
    public String createAccessToken(String roomName, String participantIdentity, String participantName) {
        if (roomName == null || roomName.isBlank()) {
            throw new IllegalArgumentException("roomName không được để trống");
        }
        if (participantIdentity == null || participantIdentity.isBlank()) {
            throw new IllegalArgumentException("participantIdentity không được để trống");
        }

        AccessToken token = new AccessToken(apiKey, apiSecret);
        token.setIdentity(participantIdentity);

        if (participantName != null && !participantName.isBlank()) {
            token.setName(participantName);
        }

        token.setTtl(30 * 60); // 30 phút (1800 giây)

        // Các grant chính thức của LiveKit Server SDK
        token.addGrants(
                new RoomName(roomName),
                new RoomJoin(true),
                new CanPublish(true),
                new CanSubscribe(true),
                new CanPublishData(true)
        );

        log.info("[LiveKit] Đã tạo Access Token cho identity={}, name={}, room={}", participantIdentity, participantName, roomName);
        return token.toJwt();
    }
}
