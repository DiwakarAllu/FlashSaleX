package com.flashsalex.notification.controller;

import com.flashsalex.notification.dto.NotificationResponse;
import com.flashsalex.notification.service.NotificationService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @GetMapping
    public List<NotificationResponse> getNotifications(@AuthenticationPrincipal Jwt jwt) {
        return notificationService.getNotifications(authenticatedUserId(jwt));
    }

    @PatchMapping("/{notificationId}/read")
    public NotificationResponse markRead(
        @AuthenticationPrincipal Jwt jwt,
        @PathVariable Long notificationId
    ) {
        return notificationService.markRead(authenticatedUserId(jwt), notificationId);
    }

    private Long authenticatedUserId(Jwt jwt) {
        try {
            long userId = Long.parseLong(jwt.getSubject());
            if (userId > 0) {
                return userId;
            }
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("JWT subject must be a positive numeric user ID");
        }
        throw new IllegalArgumentException("JWT subject must be a positive numeric user ID");
    }
}
