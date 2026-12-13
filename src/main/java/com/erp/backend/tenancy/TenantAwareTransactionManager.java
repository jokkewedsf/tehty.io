package com.erp.backend.tenancy;

import org.hibernate.Session;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Tells PostgreSQL which company the transaction acts for, so row-level security can enforce it.
 * At the start of every transaction it sets {@code app.tenant_id} and {@code app.bypass_rls} on the
 * connection from the thread's {@link TenantScope}. Settings are session-level so lazy loading after
 * the transaction (open-in-view) sees the same company; every new transaction overwrites them, so a
 * pooled connection never carries an earlier request's company into the next one.
 *
 * <p>On other databases (H2 in development) nothing is set; they have no row-level security.
 */
public class TenantAwareTransactionManager extends JpaTransactionManager {

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        super.doBegin(transaction, definition);
        EntityManagerHolder holder = (EntityManagerHolder) TransactionSynchronizationManager.getResource(obtainEntityManagerFactory());
        if (holder == null) return;
        TenantScope scope = TenantScope.current();
        holder.getEntityManager().unwrap(Session.class).doWork(connection -> ScopeSettings.apply(connection, scope));
    }

}
