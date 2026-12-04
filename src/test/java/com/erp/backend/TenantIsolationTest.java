package com.erp.backend;

import com.erp.backend.entities.Product;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.Tenant;
import com.erp.backend.repositories.ProductRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.TenantRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class TenantIsolationTest {

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private ProjectRepository projectRepository;

    @Test
    void productRepositoryShouldEnforceTenantBoundary() {
        Tenant tenant1 = new Tenant();
        tenant1.setName("Tenant One");
        tenant1.setSubdomain("tenant-one");
        tenant1 = tenantRepository.save(tenant1);

        Tenant tenant2 = new Tenant();
        tenant2.setName("Tenant Two");
        tenant2.setSubdomain("tenant-two");
        tenant2 = tenantRepository.save(tenant2);

        Product product1 = new Product();
        product1.setTenant(tenant1);
        product1.setCode("PROD-001");
        product1.setName("Product One");
        product1.setTalo80Category("01");
        product1.setUnitCost(new BigDecimal("50.00"));
        product1.setUnitPrice(new BigDecimal("100.00"));
        product1.setWholesalerName("Supplier A");
        product1 = productRepository.save(product1);

        Product product2 = new Product();
        product2.setTenant(tenant2);
        product2.setCode("PROD-002");
        product2.setName("Product Two");
        product2.setTalo80Category("02");
        product2.setUnitCost(new BigDecimal("60.00"));
        product2.setUnitPrice(new BigDecimal("120.00"));
        product2.setWholesalerName("Supplier B");
        product2 = productRepository.save(product2);

        // Verify tenant-scoped queries
        assertThat(productRepository.findByIdAndTenantId(product1.getId(), tenant1.getId())).isPresent();
        assertThat(productRepository.findByIdAndTenantId(product1.getId(), tenant2.getId())).isEmpty();
        assertThat(productRepository.findByTenantId(tenant1.getId())).hasSize(1);
        assertThat(productRepository.findByTenantId(tenant2.getId())).hasSize(1);
    }

    @Test
    void projectRepositoryShouldEnforceTenantBoundary() {
        Tenant tenant1 = new Tenant();
        tenant1.setName("Project Tenant One");
        tenant1.setSubdomain("proj-tenant-one");
        tenant1 = tenantRepository.save(tenant1);

        Tenant tenant2 = new Tenant();
        tenant2.setName("Project Tenant Two");
        tenant2.setSubdomain("proj-tenant-two");
        tenant2 = tenantRepository.save(tenant2);

        Project project1 = new Project();
        project1.setTenant(tenant1);
        project1.setName("Project A");
        project1.setClientName("Client A");
        project1.setStartDate(java.time.LocalDate.now());
        project1.setEndDate(java.time.LocalDate.now().plusDays(30));
        project1.setBudget(new BigDecimal("10000.00"));
        project1.setRealizedCost(new BigDecimal("5000.00"));
        project1 = projectRepository.save(project1);

        Project project2 = new Project();
        project2.setTenant(tenant2);
        project2.setName("Project B");
        project2.setClientName("Client B");
        project2.setStartDate(java.time.LocalDate.now());
        project2.setEndDate(java.time.LocalDate.now().plusDays(30));
        project2.setBudget(new BigDecimal("15000.00"));
        project2.setRealizedCost(new BigDecimal("7000.00"));
        project2 = projectRepository.save(project2);

        // Verify tenant-scoped queries
        assertThat(projectRepository.findByIdAndTenantId(project1.getId(), tenant1.getId())).isPresent();
        assertThat(projectRepository.findByIdAndTenantId(project1.getId(), tenant2.getId())).isEmpty();
        assertThat(projectRepository.findByTenantId(tenant1.getId())).hasSize(1);
        assertThat(projectRepository.findByTenantId(tenant2.getId())).hasSize(1);
    }
}
