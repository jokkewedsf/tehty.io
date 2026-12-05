package com.erp.backend.config;

import com.erp.backend.entities.User;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class CurrentTenant {

    public User requireUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof User user)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Kirjautuminen vaaditaan");
        }
        return user;
    }

    public Long requireId(String requestedTenantId) {
        User user = requireUser();
        Long actual = user.getTenant().getId();
        if (requestedTenantId != null && !requestedTenantId.isBlank()
            && !requestedTenantId.trim().equals(String.valueOf(actual))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tenant ei vastaa kirjautunutta käyttäjää");
        }
        TenantContext.setCurrentTenantId(String.valueOf(actual));
        return actual;
    }
}
