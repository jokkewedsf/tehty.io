package com.erp.backend.services;

import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.entities.UserInvite;
import com.erp.backend.enums.Role;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.UserInviteRepository;
import com.erp.backend.repositories.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/** Company sign-up, user invites and accepting an invite. */
@Service
public class AccountService {

    static final int MIN_PASSWORD_LENGTH = 10;
    static final Duration INVITE_LIFETIME = Duration.ofDays(7);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final UserInviteRepository inviteRepository;
    private final PasswordEncoder passwordEncoder;
    private final WorkTypeService workTypeService;
    private final Clock clock;

    public AccountService(TenantRepository tenantRepository,
                          UserRepository userRepository,
                          UserInviteRepository inviteRepository,
                          PasswordEncoder passwordEncoder,
                          WorkTypeService workTypeService) {
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.inviteRepository = inviteRepository;
        this.passwordEncoder = passwordEncoder;
        this.workTypeService = workTypeService;
        this.clock = Clock.systemUTC();
    }

    @Transactional
    public User signUp(SignUp request) {
        String companyName = required(request.companyName(), "Yrityksen nimi puuttuu");
        String businessId = required(request.businessId(), "Y-tunnus puuttuu");
        if (!FinnishBusinessId.isValid(businessId)) {
            throw new IllegalArgumentException("Y-tunnus ei ole kelvollinen");
        }
        if (tenantRepository.existsByNameIgnoreCase(companyName)) {
            throw new IllegalStateException("Yritys on jo rekisteröity");
        }
        String email = normalizeEmail(request.email());
        ensureEmailFree(email);
        checkPassword(request.password());

        Tenant tenant = new Tenant();
        tenant.setName(companyName);
        tenant.setBusinessId(businessId.trim());
        tenant.setSubdomain(uniqueSubdomain(companyName));
        tenantRepository.save(tenant);
        workTypeService.createDefaults(tenant.getId());

        return userRepository.save(newUser(tenant, required(request.firstName(), "Etunimi puuttuu"),
            required(request.lastName(), "Sukunimi puuttuu"), email, request.password(), Role.ADMIN));
    }

    /** Creates an invite and returns the one-time token. The token itself is never stored. */
    @Transactional
    public CreatedInvite invite(User admin, NewInvite request) {
        String email = normalizeEmail(request.email());
        ensureEmailFree(email);
        Role role = request.role() == null ? Role.FIELD_WORKER : request.role();

        String token = randomToken();
        Instant now = clock.instant();
        UserInvite invite = new UserInvite();
        invite.setTenant(admin.getTenant());
        invite.setEmail(email);
        invite.setFirstName(required(request.firstName(), "Etunimi puuttuu"));
        invite.setLastName(required(request.lastName(), "Sukunimi puuttuu"));
        invite.setRole(role);
        invite.setTokenHash(hash(token));
        invite.setInvitedBy(admin);
        invite.setCreatedAt(now);
        invite.setExpiresAt(now.plus(INVITE_LIFETIME));
        return new CreatedInvite(inviteRepository.save(invite), token);
    }

    @Transactional(readOnly = true)
    public List<UserInvite> openInvites(Long tenantId) {
        return inviteRepository.findOpenByTenant(tenantId);
    }

    @Transactional
    public void revokeInvite(Long tenantId, Long inviteId) {
        UserInvite invite = inviteRepository.findByIdAndTenantId(inviteId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Kutsua ei löydy"));
        if (invite.getAcceptedAt() == null && invite.getRevokedAt() == null) {
            invite.setRevokedAt(clock.instant());
        }
    }

    @Transactional(readOnly = true)
    public UserInvite findUsableInvite(String token) {
        UserInvite invite = inviteRepository.findByTokenHash(hash(required(token, "Kutsu puuttuu")))
            .orElseThrow(() -> new IllegalArgumentException("Kutsu ei ole voimassa"));
        if (!invite.isUsable(clock.instant())) {
            throw new IllegalArgumentException("Kutsu ei ole voimassa");
        }
        return invite;
    }

    @Transactional
    public User acceptInvite(String token, String password) {
        UserInvite invite = findUsableInvite(token);
        checkPassword(password);
        ensureEmailFree(invite.getEmail());
        invite.setAcceptedAt(clock.instant());
        return userRepository.save(newUser(invite.getTenant(), invite.getFirstName(), invite.getLastName(),
            invite.getEmail(), password, invite.getRole()));
    }

    @Transactional(readOnly = true)
    public List<User> users(Long tenantId) {
        return userRepository.findByTenant(tenantId);
    }

    @Transactional
    public User setActive(User admin, Long userId, boolean active) {
        User user = userRepository.findByIdAndTenantId(userId, admin.getTenant().getId())
            .orElseThrow(() -> new IllegalArgumentException("Käyttäjää ei löydy"));
        if (user.getId().equals(admin.getId()) && !active) {
            throw new IllegalStateException("Et voi poistaa omaa käyttäjääsi käytöstä");
        }
        user.setActive(active);
        return user;
    }

    public static String normalizeEmail(String email) {
        String value = required(email, "Sähköposti puuttuu").toLowerCase(Locale.ROOT);
        if (!value.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
            throw new IllegalArgumentException("Sähköposti ei ole kelvollinen");
        }
        return value;
    }

    static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private User newUser(Tenant tenant, String firstName, String lastName, String email, String password, Role role) {
        User user = new User();
        user.setTenant(tenant);
        user.setFirstName(firstName);
        user.setLastName(lastName);
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(password));
        user.setRole(role);
        return user;
    }

    private void ensureEmailFree(String email) {
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new IllegalStateException("Sähköposti on jo käytössä");
        }
    }

    private static void checkPassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("Salasanassa on oltava vähintään " + MIN_PASSWORD_LENGTH + " merkkiä");
        }
    }

    private String uniqueSubdomain(String companyName) {
        String base = Normalizer.normalize(companyName, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("\\b(oy|oyj|ab|ky|tmi|ay)\\b", "")
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("(^-+|-+$)", "");
        if (base.isEmpty()) base = "yritys";
        if (base.length() > 40) base = base.substring(0, 40).replaceAll("-+$", "");
        String candidate = base;
        for (int n = 2; tenantRepository.existsBySubdomain(candidate); n++) {
            candidate = base + "-" + n;
        }
        return candidate;
    }

    private static String randomToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String required(String value, String message) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(message);
        return value.trim();
    }

    public record SignUp(String companyName, String businessId, String firstName, String lastName,
                         String email, String password) {
    }

    public record NewInvite(String email, String firstName, String lastName, Role role) {
    }

    public record CreatedInvite(UserInvite invite, String token) {
    }
}
