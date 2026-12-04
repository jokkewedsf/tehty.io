package com.erp.backend.config;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class TenantRepositoryInterceptor {

    @PersistenceContext
    private EntityManager entityManager;

    public <T> TypedQuery<T> applyTenantFilter(Class<T> entityClass, String tenantFieldName, String baseQuery) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<T> cq = cb.createQuery(entityClass);
        Root<T> root = cq.from(entityClass);

        String tenantId = TenantContext.getCurrentTenantId();
        List<Predicate> predicates = new ArrayList<>();
        if (tenantId != null && !tenantId.isBlank()) {
            predicates.add(cb.equal(root.get(tenantFieldName), tenantId));
        }

        if (!predicates.isEmpty()) {
            cq.where(predicates.toArray(new Predicate[0]));
        }

        return entityManager.createQuery(cq);
    }
}
