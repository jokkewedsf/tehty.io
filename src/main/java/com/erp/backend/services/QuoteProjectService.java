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

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.quotes.QuoteOptionService quoteOptions;


    private final QuoteRepository quoteRepository;
    private final ProjectRepository projectRepository;

    public QuoteProjectService(QuoteRepository quoteRepository, ProjectRepository projectRepository) {
        this.quoteRepository = quoteRepository;
        this.projectRepository = projectRepository;
    }

    @Transactional
    public Project convertAcceptedQuote(Long tenantId, Long quoteId, String requestedName) {
        Quote quote = quoteRepository.findByIdAndTenantId(quoteId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Tarjousta ei löydy"));
        if (quote.getStatus() != QuoteStatus.ACCEPTED) {
            throw new IllegalStateException("Vain hyväksytystä tarjouksesta voi luoda työn");
        }
        if (quote.getConvertedProjectId() != null) {
            throw new IllegalStateException("Tarjouksesta on jo luotu työ");
        }

        Project project = new Project();
        project.setTenant(quote.getTenant());
        project.setCustomer(quote.getCustomer());
        project.setName(requestedName == null || requestedName.isBlank() ? quote.getTitle() : requestedName.trim());
        project.setClientName(quote.getCustomer().getName());
        project.setStatus(ProjectStatus.PLANNING);
        project.setStartDate(LocalDate.now());
        project.setEndDate(LocalDate.now().plusDays(90));
        // The options the customer chose (Lisävalinnat) belong to the job too.
        BigDecimal chosen = quoteOptions == null ? BigDecimal.ZERO : quoteOptions.chosenWithVat(quote.getId());
        project.setBudget((quote.getTotalAmount() == null ? BigDecimal.ZERO : quote.getTotalAmount()).add(chosen));
        project.setRealizedCost(BigDecimal.ZERO);
        project.setProgressPercent(BigDecimal.ZERO);
        project.setDescription("Luotu tarjouksesta " + quote.getQuoteNumber());
        project.setCode(ProjectNumbers.next(projectRepository.findByTenantId(tenantId)));
        String address = quote.getCustomer().getAddress();
        if (address != null && !address.isBlank()) project.setSiteAddress(address.trim());
        Project saved = projectRepository.save(project);
        quote.setConvertedProjectId(saved.getId());
        quoteRepository.save(quote);
        return saved;
    }
}