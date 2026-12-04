package com.erp.backend.config;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Tenant context validation aspect that ensures critical operations have tenant context set.
 * Only active in production profile to avoid test complications.
 */
@Aspect
@Component
@Profile("prod")
public class TenantValidationAspect {

    @Before("execution(* com.erp.backend.services.QuoteCalculationService.*(..)) || " +
            "execution(* com.erp.backend.services.PriceImportService.*(..)) || " +
            "execution(* com.erp.backend.controllers.*.*(..)) && !execution(* com.erp.backend.controllers.AuthController.*(..))")
    public void validateTenantContext(JoinPoint joinPoint) {
        String tenantId = TenantContext.getCurrentTenantId();
        if (tenantId == null || tenantId.isBlank()) {
            String methodName = joinPoint.getSignature().getName();
            String className = joinPoint.getSignature().getDeclaringTypeName();
            throw new IllegalStateException(
                "Tenant context required for " + className + "." + methodName + "()");
        }
    }
}

