package com.kiemjob.backend.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

import java.security.Principal;
import java.util.Locale;
import java.util.Map;

@Component
public class StompHandshakeHandler extends DefaultHandshakeHandler {

    private static final Logger log = LoggerFactory.getLogger(StompHandshakeHandler.class);

    @Override
    protected Principal determineUser(
            ServerHttpRequest request,
            WebSocketHandler wsHandler,
            Map<String, Object> attributes
    ) {
        Object emailObj = attributes != null ? attributes.get("wsEmail") : null;
        if (emailObj instanceof String email && !email.isBlank()) {
            String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
            log.info("[WebSocket Handshake] Gán Principal cho WebSocket session: {}", normalizedEmail);
            return () -> normalizedEmail;
        }

        return super.determineUser(request, wsHandler, attributes);
    }
}
