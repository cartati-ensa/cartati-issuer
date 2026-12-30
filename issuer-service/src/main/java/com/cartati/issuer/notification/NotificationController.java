package com.cartati.issuer.notification;

import com.cartati.issuer.security.CurrentUserId;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** CFL-30 : les 20 dernières nouvelles du porteur connecté (rôle CLIENT, SecurityConfig). */
@RestController
@RequestMapping("/api/v1/cardholder/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public List<NotificationResponse> latest(@CurrentUserId UUID ownerUserId) {
        return notificationService.latest(ownerUserId);
    }
}
