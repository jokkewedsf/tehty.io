package com.erp.backend.provisioning;

import java.time.Instant;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.erp.backend.entities.ProvisioningRun;
import com.erp.backend.repositories.ProvisioningRunRepository;

/**
 * Writes provisioning runs in their own transactions, so the log survives when the provisioning
 * itself is rolled back.
 */
@Component
class ProvisioningLog {

    private final ProvisioningRunRepository runs;

    ProvisioningLog(ProvisioningRunRepository runs) {
        this.runs = runs;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ProvisioningRun start(ProvisioningRun existing, String key, String companyName, String ownerEmail) {
        ProvisioningRun run = existing == null ? new ProvisioningRun() : runs.findById(existing.getId()).orElseThrow();
        Instant now = Instant.now();
        if (existing == null) {
            run.setIdempotencyKey(key);
            run.setCreatedAt(now);
        }
        run.setStatus(ProvisioningRun.Status.RUNNING);
        run.setCompanyName(truncate(companyName, 200));
        run.setOwnerEmail(truncate(ownerEmail, 200));
        run.setError(null);
        run.setUpdatedAt(now);
        return runs.saveAndFlush(run);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(Long runId, Long tenantId, String steps) {
        ProvisioningRun run = runs.findById(runId).orElseThrow();
        run.setStatus(ProvisioningRun.Status.COMPLETED);
        run.setTenantId(tenantId);
        run.setSteps(truncate(steps, 4000));
        run.setUpdatedAt(Instant.now());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void fail(Long runId, String steps, String error) {
        ProvisioningRun run = runs.findById(runId).orElseThrow();
        run.setStatus(ProvisioningRun.Status.FAILED);
        run.setSteps(truncate(steps, 4000));
        run.setError(truncate(error, 2000));
        run.setUpdatedAt(Instant.now());
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
