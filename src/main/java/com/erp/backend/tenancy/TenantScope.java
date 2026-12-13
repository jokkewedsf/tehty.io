package com.erp.backend.tenancy;

import java.util.function.Supplier;

/**
 * Which company's rows the current thread may see in PostgreSQL. Row-level security policies read
 * it from the session settings {@code app.tenant_id} and {@code app.bypass_rls}, which
 * {@link TenantAwareTransactionManager} sets at the start of every transaction.
 *
 * <ul>
 *   <li>{@link #tenant(long)}: a logged-in user's company. The normal case for API requests.</li>
 *   <li>{@link #NONE}: no rows at all. The default for web requests until a user is known.</li>
 *   <li>{@link #SYSTEM}: every company. For code that must look across companies on purpose: login,
 *       sign-up, invite and portal links (looked up by email or token), startup seeding, background
 *       jobs and platform administration. Threads without a scope (startup, schedulers, tests) run as
 *       system; web requests never do unless TenantScopeFilter or {@link #asSystem} says so.</li>
 * </ul>
 */
public record TenantScope(Long tenantId, boolean system) {

    public static final TenantScope NONE = new TenantScope(null, false);
    public static final TenantScope SYSTEM = new TenantScope(null, true);

    private static final ThreadLocal<TenantScope> CURRENT = new ThreadLocal<>();

    public static TenantScope tenant(long tenantId) {
        return new TenantScope(tenantId, false);
    }

    public static TenantScope current() {
        TenantScope scope = CURRENT.get();
        return scope == null ? SYSTEM : scope;
    }

    /** Sets the thread's scope, and the open connection's if a transaction is already running. */
    public static void set(TenantScope scope) {
        CURRENT.set(scope);
        ScopeSettings.applyToCurrentTransaction(scope);
    }

    public static void clear() {
        CURRENT.remove();
        ScopeSettings.applyToCurrentTransaction(current());
    }

    /**
     * Runs work across companies on purpose, then restores the previous scope. Inside a running
     * transaction the open connection is switched too, and switched back afterwards.
     */
    public static <T> T asSystem(Supplier<T> work) {
        return callAs(SYSTEM, work);
    }

    /** Runs work in the given scope, then restores the previous one (the open transaction is switched too). */
    public static <T> T callAs(TenantScope scope, Supplier<T> work) {
        TenantScope previous = CURRENT.get();
        CURRENT.set(scope);
        ScopeSettings.applyToCurrentTransaction(scope);
        try {
            return work.get();
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
            ScopeSettings.applyToCurrentTransaction(current());
        }
    }

    /** Value for app.tenant_id: the company id, or empty. */
    String tenantSetting() {
        return tenantId == null ? "" : tenantId.toString();
    }

    /** Value for app.bypass_rls. */
    String bypassSetting() {
        return system ? "on" : "off";
    }
}
