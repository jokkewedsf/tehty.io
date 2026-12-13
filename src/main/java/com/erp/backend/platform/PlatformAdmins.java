package com.erp.backend.platform;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.erp.backend.entities.User;

/**
 * Who runs the platform: the users whose email is listed in PLATFORM_ADMIN_EMAILS. They manage all
 * companies at /api/v1/platform. Being a platform admin is separate from any role in a company.
 *
 * <p>Sign up (or be invited) with the email first, then list it: whoever holds the account with that
 * email becomes a platform admin.
 */
@Component
public class PlatformAdmins {

    public static final String ROLE = "ROLE_PLATFORM_ADMIN";

    private final Set<String> emails;

    public PlatformAdmins(@Value("${app.platform-admins:}") String emails) {
        this.emails = Arrays.stream(emails.split(","))
            .map(email -> email.trim().toLowerCase(Locale.ROOT))
            .filter(email -> !email.isEmpty())
            .collect(Collectors.toUnmodifiableSet());
    }

    public boolean isPlatformAdmin(User user) {
        return user != null && user.isEnabled() && emails.contains(user.getEmail().toLowerCase(Locale.ROOT));
    }
}
