package com.erp.backend.push;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.entities.User;

/** The native app registers its push token after login and removes it on logout. */
@RestController
public class DeviceController {

    public record Device(String platform, String token) {
    }

    private final PushService push;

    public DeviceController(PushService push) {
        this.push = push;
    }

    @PostMapping("/api/me/devices")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void register(@AuthenticationPrincipal User user, @RequestBody Device device) {
        push.register(user, device == null ? null : device.platform(), device == null ? null : device.token());
    }

    @DeleteMapping("/api/me/devices")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unregister(@AuthenticationPrincipal User user, @RequestParam String token) {
        push.unregister(user, token);
    }

    /** For a person to check notifications reach their phone (Asetukset > Yhdistä puhelin). */
    @PostMapping("/api/me/devices/test")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void test(@AuthenticationPrincipal User user) {
        push.notify(user.getTenant().getId(), java.util.List.of(user.getId()), "Kenttä", "Ilmoitukset toimivat tässä puhelimessa.", Map.of("type", "test"));
    }
}
