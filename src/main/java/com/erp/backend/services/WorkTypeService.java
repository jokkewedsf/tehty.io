package com.erp.backend.services;

import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.WorkType;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.WorkTypeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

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
            .orElseThrow(() -> new IllegalArgumentException("Yritystä ei löydy"));
        WorkType workType = new WorkType();
        workType.setTenant(tenant);
        workType.setCreatedAt(LocalDateTime.now());
        apply(workType, name, hourlyRate, costRate, billable, description);
        String wanted = code == null || code.isBlank() ? codeFrom(workType.getName()) : code.trim().toUpperCase(Locale.ROOT);
        String unique = wanted;
        for (int n = 2; workTypeRepository.findByTenantIdAndCode(tenantId, unique).isPresent(); n++) unique = wanted + "-" + n;
        workType.setCode(unique);
        return workTypeRepository.save(workType);
    }

    @Transactional
    public WorkType updateWorkType(Long tenantId, Long workTypeId, String name, BigDecimal hourlyRate,
                                   BigDecimal costRate, Boolean billable, String description) {
        WorkType workType = workTypeRepository.findByIdAndTenantId(workTypeId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Työlajia ei löydy"));
        apply(workType, name, hourlyRate, costRate, billable, description);
        return workType;
    }

    /** The work types every new company starts with; prices can be changed in Settings. */
    @Transactional
    public void createDefaults(Long tenantId) {
        createWorkType(tenantId, "Asennustyö", "AS", new BigDecimal("58.50"), new BigDecimal("36.00"), true, null);
        createWorkType(tenantId, "Huolto ja korjaus", "HU", new BigDecimal("52.00"), new BigDecimal("32.00"), true, null);
        createWorkType(tenantId, "Suunnittelu", "SU", new BigDecimal("75.00"), new BigDecimal("45.00"), true, null);
    }

    private static void apply(WorkType workType, String name, BigDecimal hourlyRate, BigDecimal costRate,
                              Boolean billable, String description) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Työlajin nimi puuttuu");
        if (hourlyRate == null || hourlyRate.signum() < 0) throw new IllegalArgumentException("Myyntihinta puuttuu tai on negatiivinen");
        if (costRate == null || costRate.signum() < 0) throw new IllegalArgumentException("Kustannushinta puuttuu tai on negatiivinen");
        workType.setName(name.trim());
        workType.setHourlyRate(hourlyRate);
        workType.setCostRate(costRate);
        workType.setBillable(billable == null || billable);
        workType.setDescription(description == null || description.isBlank() ? null : description.trim());
        workType.setUpdatedAt(LocalDateTime.now());
    }

    private static String codeFrom(String name) {
        String letters = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
            .replaceAll("[^A-Za-z]", "").toUpperCase(Locale.ROOT);
        return letters.isEmpty() ? "TL" : letters.substring(0, Math.min(2, letters.length()));
    }
}
