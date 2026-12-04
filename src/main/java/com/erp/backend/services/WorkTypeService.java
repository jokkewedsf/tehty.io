package com.erp.backend.services;

import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.WorkType;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.WorkTypeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
public class WorkTypeService {

    private final WorkTypeRepository workTypeRepository;
    private final TenantRepository tenantRepository;

    public WorkTypeService(WorkTypeRepository workTypeRepository, TenantRepository tenantRepository) {
        this.workTypeRepository = workTypeRepository;
        this.tenantRepository = tenantRepository;
    }

    @Transactional(readOnly = true)
    public List<WorkType> findByTenant(Long tenantId) {
        return workTypeRepository.findByTenantId(tenantId);
    }

    @Transactional
    public WorkType createWorkType(Long tenantId, String name, String code, BigDecimal hourlyRate,
                                  BigDecimal costRate, Boolean billable, String description) {
        Tenant tenant = tenantRepository.findById(tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Tenant not found: " + tenantId));

        WorkType workType = new WorkType();
        workType.setTenant(tenant);
        workType.setName(name == null || name.isBlank() ? "Unnamed work type" : name.trim());
        workType.setCode(code == null || code.isBlank() ? "WT-" + System.currentTimeMillis() : code.trim());
        workType.setHourlyRate(hourlyRate == null ? BigDecimal.ZERO : hourlyRate);
        workType.setCostRate(costRate == null ? BigDecimal.ZERO : costRate);
        workType.setBillable(billable == null || billable);
        workType.setDescription(description);
        return workTypeRepository.save(workType);
    }
}