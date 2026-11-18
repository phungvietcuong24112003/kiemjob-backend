package com.kiemjob.backend.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.web.socket.WebSocketHandler;

import java.security.Principal;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StompHandshakeHandlerTest {

    private final StompHandshakeHandler handler = new StompHandshakeHandler();

    @Test
    @DisplayName("determineUser: Trích xuất và chuẩn hóa wsEmail từ attributes thành Principal")
    void determineUser_extractsAndNormalizesWsEmail() {
        ServerHttpRequest request = mock(ServerHttpRequest.class);
        WebSocketHandler wsHandler = mock(WebSocketHandler.class);
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("wsEmail", " Candidate@KiemJob.COM ");

        Principal principal = handler.determineUser(request, wsHandler, attributes);

        assertThat(principal).isNotNull();
        assertThat(principal.getName()).isEqualTo("candidate@kiemjob.com");
    }

    @Test
    @DisplayName("determineUser: Khi attributes không có wsEmail thì fallback về request.getPrincipal()")
    void determineUser_fallbackWhenWsEmailAbsent() {
        ServerHttpRequest request = mock(ServerHttpRequest.class);
        WebSocketHandler wsHandler = mock(WebSocketHandler.class);
        Principal mockPrincipal = () -> "fallback@kiemjob.com";
        when(request.getPrincipal()).thenReturn(mockPrincipal);

        Map<String, Object> attributes = new HashMap<>();

        Principal principal = handler.determineUser(request, wsHandler, attributes);

        assertThat(principal).isNotNull();
        assertThat(principal.getName()).isEqualTo("fallback@kiemjob.com");
    }
}
