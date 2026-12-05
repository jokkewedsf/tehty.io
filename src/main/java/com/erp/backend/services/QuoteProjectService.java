package com.erp.backend.services;

import com.erp.backend.entities.Project;
import com.erp.backend.entities.Quote;
import com.erp.backend.enums.ProjectStatus;
import com.erp.backend.enums.QuoteStatus;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.QuoteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

@Service
public class QuoteProjectService {

    private final QuoteRepository quoteRepository;
    private final ProjectRepository projectRepository;

    public QuoteProjectService(QuoteRepository quoteRepository, ProjectRepository projectRepository) {
        this.quoteRepository = quoteRepository;
        this.projectRepository = projectRepository;
    }

    @Transactional
    public Project convertAcceptedQuote(Long tenantId, Long quoteId, String requestedName) {
        Quote quote = quoteRepository.findByIdAndTenantId(quoteId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Quote not found for tenant: " + tenantId));
        if (quote.getStatus() != QuoteStatus.ACCEPTED) {
            throw new IllegalStateException("Only accepted quotes can be converted to projects");
        }

        Project project = new Project();
        project.setTenant(quote.getTenant());
        project.setCustomer(quote.getCustomer());
        project.setName(requestedName == null || requestedName.isBlank() ? quote.getTitle() : requestedName.trim());
        project.setClientName(quote.getCustomer().getName());
        project.setStatus(ProjectStatus.PLANNING);
        project.setStartDate(LocalDate.now());
        project.setEndDate(LocalDate.now().plusDays(90));
        project.setBudget(quote.getTotalAmount() == null ? BigDecimal.ZERO : quote.getTotalAmount());
        project.setRealizedCost(BigDecimal.ZERO);
        project.setProgressPercent(BigDecimal.ZERO);
        project.setDescription("Luotu tarjouksesta " + quote.getQuoteNumber());
        project.setCode("TY-" + (2400 + projectRepository.findByTenantId(tenantId).size() + 1));
        Project saved = projectRepository.save(project);
        quote.setConvertedProjectId(saved.getId());
        quoteRepository.save(quote);
        return saved;
    }
}