package com.kiemjob.backend.controller;

import com.kiemjob.backend.dto.call.CallInitiateRequest;
import com.kiemjob.backend.dto.call.CallResponse;
import com.kiemjob.backend.service.CallService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/calls")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class CallController {

    private final CallService callService;

    /**
     * Khởi tạo cuộc gọi mới từ Conversation.
     * POST /api/calls/initiate
     */
    @PostMapping("/initiate")
    public ResponseEntity<CallResponse> initiateCall(
            @Valid @RequestBody CallInitiateRequest request,
            Authentication authentication
    ) {
        CallResponse response = callService.initiateCall(request, authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Người nhận chấp nhận cuộc gọi.
     * POST /api/calls/{callId}/accept
     * Trả về Token của Receiver qua REST response.
     */
    @PostMapping("/{callId}/accept")
    public ResponseEntity<CallResponse> acceptCall(
            @PathVariable Long callId,
            Authentication authentication
    ) {
        CallResponse response = callService.acceptCall(callId, authentication.getName());
        return ResponseEntity.ok(response);
    }

    /**
     * Lấy token LiveKit của chính mình khi cuộc gọi đã ACCEPTED.
     * GET /api/calls/{callId}/token
     */
    @GetMapping("/{callId}/token")
    public ResponseEntity<CallResponse> getCallToken(
            @PathVariable Long callId,
            Authentication authentication
    ) {
        CallResponse response = callService.getCallToken(callId, authentication.getName());
        return ResponseEntity.ok(response);
    }

    /**
     * Người nhận từ chối cuộc gọi.
     * POST /api/calls/{callId}/reject
     */
    @PostMapping("/{callId}/reject")
    public ResponseEntity<Map<String, String>> rejectCall(
            @PathVariable Long callId,
            Authentication authentication
    ) {
        callService.rejectCall(callId, authentication.getName());
        return ResponseEntity.ok(Map.of("message", "Cuộc gọi đã bị từ chối"));
    }

    /**
     * Người gọi hủy cuộc gọi khi đang đổ chuông.
     * POST /api/calls/{callId}/cancel
     */
    @PostMapping("/{callId}/cancel")
    public ResponseEntity<Map<String, String>> cancelCall(
            @PathVariable Long callId,
            Authentication authentication
    ) {
        callService.cancelCall(callId, authentication.getName());
        return ResponseEntity.ok(Map.of("message", "Đã hủy cuộc gọi"));
    }

    /**
     * Kết thúc cuộc gọi đang diễn ra.
     * POST /api/calls/{callId}/end
     */
    @PostMapping("/{callId}/end")
    public ResponseEntity<Map<String, String>> endCall(
            @PathVariable Long callId,
            Authentication authentication
    ) {
        callService.endCall(callId, authentication.getName());
        return ResponseEntity.ok(Map.of("message", "Cuộc gọi đã kết thúc"));
    }

    /**
     * Lấy cuộc gọi đang hoạt động của người dùng (nếu có, dùng để phục hồi sau khi F5).
     * GET /api/calls/active
     */
    @GetMapping("/active")
    public ResponseEntity<CallResponse> getActiveCall(
            Authentication authentication
    ) {
        CallResponse response = callService.getActiveCall(authentication.getName());
        if (response == null) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok(response);
    }
}
