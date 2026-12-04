package com.erp.backend.controllers;

import com.erp.backend.config.TenantContext;
import com.erp.backend.entities.PriceList;
import com.erp.backend.entities.Product;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.Quote;
import com.erp.backend.repositories.PriceListRepository;
import com.erp.backend.repositories.ProductRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.QuoteRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {

    private final ProductRepository productRepository;
    private final PriceListRepository priceListRepository;
    private final ProjectRepository projectRepository;
    private final QuoteRepository quoteRepository;

    public AdminController(ProductRepository productRepository,
                          PriceListRepository priceListRepository,
                          ProjectRepository projectRepository,
                          QuoteRepository quoteRepository) {
        this.productRepository = productRepository;
        this.priceListRepository = priceListRepository;
        this.projectRepository = projectRepository;
        this.quoteRepository = quoteRepository;
    }

    @GetMapping("/dashboard")
    public ResponseEntity<String> dashboard() {
        return ResponseEntity.ok("Admin dashboard for tenant: " + TenantContext.getCurrentTenantId());
    }

    @GetMapping("/products")
    public ResponseEntity<List<Product>> listProducts() {
        return ResponseEntity.ok(productRepository.findAll());
    }

    @PostMapping("/products")
    public ResponseEntity<Product> createProduct(@RequestBody Product product) {
        return ResponseEntity.ok(productRepository.save(product));
    }

    @GetMapping("/price-lists")
    public ResponseEntity<List<PriceList>> listPriceLists() {
        return ResponseEntity.ok(priceListRepository.findAll());
    }

    @PostMapping("/price-lists")
    public ResponseEntity<PriceList> createPriceList(@RequestBody PriceList priceList) {
        return ResponseEntity.ok(priceListRepository.save(priceList));
    }

    @GetMapping("/projects")
    public ResponseEntity<List<Project>> listProjects() {
        return ResponseEntity.ok(projectRepository.findAll());
    }

    @PostMapping("/projects")
    public ResponseEntity<Project> createProject(@RequestBody Project project) {
        return ResponseEntity.ok(projectRepository.save(project));
    }

    @GetMapping("/quotes")
    public ResponseEntity<List<Quote>> listQuotes() {
        return ResponseEntity.ok(quoteRepository.findAll());
    }

    @PostMapping("/quotes")
    public ResponseEntity<Quote> createQuote(@RequestBody Quote quote) {
        quote.setCreatedAt(LocalDateTime.now());
        quote.setTargetMargin(quote.getTargetMargin() == null ? BigDecimal.ZERO : quote.getTargetMargin());
        return ResponseEntity.ok(quoteRepository.save(quote));
    }
}
