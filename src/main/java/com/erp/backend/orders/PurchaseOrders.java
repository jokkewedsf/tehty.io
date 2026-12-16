package com.erp.backend.orders;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.email.EmailOutbox;
import com.erp.backend.entities.JobMaterial;
import com.erp.backend.entities.Material;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.PurchaseInvoice;
import com.erp.backend.entities.User;
import com.erp.backend.jobs.JobCostRepository;
import com.erp.backend.jobs.JobRows;
import com.erp.backend.repositories.JobMaterialRepository;
import com.erp.backend.repositories.MaterialRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.PurchaseInvoiceRepository;
import com.erp.backend.services.AuditService;

/**
 * Purchase orders (tilaukset) to suppliers for a job. An order is drafted from the company's
 * materials or free text, sent to the supplier by email, confirmed, and received: received catalogue
 * rows are booked on the job as materials at the ordered price, free-text rows as a material cost.
 * When the supplier's invoice arrives it is linked to the order, and the difference is shown.
 * Office users only.
 */
@Service
public class PurchaseOrders {

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.erp.backend.pricing.PriceRules priceRules;


    private static final Set<String> NEXT = Set.of("SENT", "CONFIRMED", "CANCELLED");

    public record LineInput(Long materialId, String description, BigDecimal quantity, String unit, BigDecimal unitPrice) {
    }

    public record OrderInput(String supplierName, String supplierEmail, String deliveryAddress, LocalDate deliveryDate, String notes,
                             List<LineInput> lines) {
    }

    public record LineView(Long id, Long materialId, String description, BigDecimal quantity, String unit, BigDecimal unitPrice, BigDecimal total) {
    }

    public record OrderView(Long id, Long projectId, String number, String supplierName, String supplierEmail, String deliveryAddress,
                            LocalDate deliveryDate, String notes, String status, BigDecimal total, List<LineView> lines,
                            Long purchaseInvoiceId, String purchaseInvoiceNumber, BigDecimal invoicedNet, BigDecimal difference,
                            String createdByName, Instant sentAt, Instant receivedAt, Instant createdAt) {
    }

    private final PurchaseOrderRepository orders;
    private final PurchaseOrderLineRepository lines;
    private final ProjectRepository projects;
    private final MaterialRepository materials;
    private final JobMaterialRepository jobMaterials;
    private final JobCostRepository costs;
    private final PurchaseInvoiceRepository purchaseInvoices;
    private final EmailOutbox outbox;
    private final AuditService audit;

    public PurchaseOrders(PurchaseOrderRepository orders, PurchaseOrderLineRepository lines, ProjectRepository projects,
                          MaterialRepository materials, JobMaterialRepository jobMaterials, JobCostRepository costs,
                          PurchaseInvoiceRepository purchaseInvoices, EmailOutbox outbox, AuditService audit) {
        this.orders = orders;
        this.lines = lines;
        this.projects = projects;
        this.materials = materials;
        this.jobMaterials = jobMaterials;
        this.costs = costs;
        this.purchaseInvoices = purchaseInvoices;
        this.outbox = outbox;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<OrderView> forJob(User user, Long projectId) {
        requireOffice(user);
        project(user, projectId);
        return orders.findByProjectIdOrderByCreatedAtDesc(projectId).stream().map(this::view).toList();
    }

    @Transactional
    public OrderView create(User user, Long projectId, OrderInput input) {
        requireOffice(user);
        Project project = project(user, projectId);
        OrderRows.Order order = new OrderRows.Order();
        order.setTenantId(user.getTenant().getId());
        order.setProjectId(projectId);
        order.setNumber(nextNumber(user.getTenant().getId()));
        order.setCreatedByName((user.getFirstName() + " " + user.getLastName()).trim());
        apply(order, input, project);
        orders.save(order);
        replaceLines(user, order, input.lines());
        audit.record("purchase_order.created", "Project", projectId, order.getNumber() + " " + order.getSupplierName());
        return view(order);
    }

    @Transactional
    public OrderView update(User user, Long projectId, Long orderId, OrderInput input) {
        requireOffice(user);
        Project project = project(user, projectId);
        OrderRows.Order order = order(user, projectId, orderId);
        if (!order.getStatus().equals("DRAFT")) throw conflict("Lähetettyä tilausta ei voi enää muuttaa. Peru se ja tee uusi.");
        apply(order, input, project);
        replaceLines(user, order, input.lines());
        return view(order);
    }

    /** Sends the order to the supplier's email (when given) and marks it sent. */
    @Transactional
    public OrderView send(User user, Long projectId, Long orderId) {
        requireOffice(user);
        Project project = project(user, projectId);
        OrderRows.Order order = order(user, projectId, orderId);
        if (!order.getStatus().equals("DRAFT")) throw conflict("Tilaus on jo lähetetty.");
        List<OrderRows.Line> rows = lines.findByOrderIdOrderByPositionAsc(orderId);
        if (rows.isEmpty()) throw bad("Lisää tilaukselle rivejä.");
        if (order.getSupplierEmail() != null) {
            outbox.queue(user.getTenant().getId(), "purchase-order-" + order.getId(), order.getSupplierEmail(),
                "Tilaus " + order.getNumber() + " – " + user.getTenant().getName(), emailBody(user, project, order, rows));
        }
        order.setStatus("SENT");
        order.setSentAt(Instant.now());
        order.setUpdatedAt(Instant.now());
        audit.record("purchase_order.sent", "Project", projectId, order.getNumber() + (order.getSupplierEmail() == null ? "" : " → " + order.getSupplierEmail()));
        return view(order);
    }

    /** CONFIRMED (the supplier confirmed) or CANCELLED. */
    @Transactional
    public OrderView setStatus(User user, Long projectId, Long orderId, String status) {
        requireOffice(user);
        project(user, projectId);
        OrderRows.Order order = order(user, projectId, orderId);
        if (!NEXT.contains(status) || status.equals("SENT")) throw bad("Tuntematon tila.");
        if (order.getStatus().equals("RECEIVED")) throw conflict("Vastaanotettua tilausta ei voi muuttaa.");
        if (status.equals("CONFIRMED") && !order.getStatus().equals("SENT")) throw conflict("Vahvista vasta lähetetty tilaus.");
        order.setStatus(status);
        order.setUpdatedAt(Instant.now());
        audit.record("purchase_order." + status.toLowerCase(), "Project", projectId, order.getNumber());
        return view(order);
    }

    /**
     * Goods arrived: catalogue rows go on the job as materials at the ordered price (the job's sales
     * price comes from the catalogue), free-text rows as one material cost. Done once.
     */
    @Transactional
    public OrderView receive(User user, Long projectId, Long orderId) {
        requireOffice(user);
        Project project = project(user, projectId);
        OrderRows.Order order = order(user, projectId, orderId);
        if (!order.getStatus().equals("SENT") && !order.getStatus().equals("CONFIRMED")) throw conflict("Vastaanota vain lähetetty tilaus.");
        BigDecimal freeText = BigDecimal.ZERO;
        for (OrderRows.Line row : lines.findByOrderIdOrderByPositionAsc(orderId)) {
            Material material = row.getMaterialId() == null ? null
                : materials.findByIdAndTenantId(row.getMaterialId(), user.getTenant().getId()).orElse(null);
            BigDecimal price = row.getUnitPrice() == null ? BigDecimal.ZERO : row.getUnitPrice();
            if (material != null) {
                JobMaterial booked = new JobMaterial();
                booked.setTenant(project.getTenant());
                booked.setProject(project);
                booked.setMaterial(material);
                booked.setQuantity(row.getQuantity());
                booked.setUnitPrice(priceRules == null ? material.getSalesPrice() : priceRules.priceFor(project.getTenant().getId(), project.getCustomer(), material));
                booked.setUnitCost(row.getUnitPrice() != null ? row.getUnitPrice() : material.getPurchasePrice());
                jobMaterials.save(booked);
            } else {
                freeText = freeText.add(row.getQuantity().multiply(price));
            }
        }
        if (freeText.signum() > 0) {
            JobRows.Cost cost = new JobRows.Cost();
            cost.setTenantId(user.getTenant().getId());
            cost.setProjectId(projectId);
            cost.setCostDate(LocalDate.now());
            cost.setCostType("MATERIAL");
            cost.setDescription("Tilaus " + order.getNumber() + ", " + order.getSupplierName());
            cost.setAmount(freeText.setScale(2, RoundingMode.HALF_UP));
            cost.setCreatedById(user.getId());
            costs.save(cost);
        }
        order.setStatus("RECEIVED");
        order.setReceivedAt(Instant.now());
        order.setUpdatedAt(Instant.now());
        audit.record("purchase_order.received", "Project", projectId, order.getNumber());
        return view(order);
    }

    /** Links the supplier's invoice to the order (null unlinks); the view then shows the difference. */
    @Transactional
    public OrderView linkInvoice(User user, Long projectId, Long orderId, Long purchaseInvoiceId) {
        requireOffice(user);
        project(user, projectId);
        OrderRows.Order order = order(user, projectId, orderId);
        if (purchaseInvoiceId != null) {
            purchaseInvoices.findByIdAndTenantId(purchaseInvoiceId, user.getTenant().getId()).orElseThrow(() -> bad("Ostolaskua ei löydy."));
        }
        order.setPurchaseInvoiceId(purchaseInvoiceId);
        order.setUpdatedAt(Instant.now());
        return view(order);
    }

    @Transactional
    public void delete(User user, Long projectId, Long orderId) {
        requireOffice(user);
        project(user, projectId);
        OrderRows.Order order = order(user, projectId, orderId);
        if (!order.getStatus().equals("DRAFT")) throw conflict("Vain luonnoksen voi poistaa. Peru lähetetty tilaus.");
        lines.deleteByOrder(orderId);
        orders.delete(order);
    }

    @Transactional(readOnly = true)
    public int openCount(Long projectId) {
        return (int) orders.findByProjectIdOrderByCreatedAtDesc(projectId).stream()
            .filter((order) -> order.getStatus().equals("DRAFT") || order.getStatus().equals("SENT") || order.getStatus().equals("CONFIRMED")).count();
    }

    // ---- helpers -----------------------------------------------------------------------------

    private void apply(OrderRows.Order order, OrderInput input, Project project) {
        order.setSupplierName(required(input.supplierName(), 160, "Toimittaja"));
        String email = optional(input.supplierEmail(), 320, "Sähköposti");
        if (email != null && !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw bad("Tarkista toimittajan sähköposti.");
        order.setSupplierEmail(email);
        String address = optional(input.deliveryAddress(), 300, "Toimitusosoite");
        order.setDeliveryAddress(address != null ? address : project.getSiteAddress());
        order.setDeliveryDate(input.deliveryDate());
        order.setNotes(optional(input.notes(), 2000, "Lisätiedot"));
        order.setUpdatedAt(Instant.now());
    }

    private void replaceLines(User user, OrderRows.Order order, List<LineInput> input) {
        if (input == null || input.isEmpty()) throw bad("Lisää tilaukselle vähintään yksi rivi.");
        if (input.size() > 200) throw bad("Tilauksella voi olla enintään 200 riviä.");
        lines.deleteByOrder(order.getId());
        lines.flush();
        int position = 0;
        for (LineInput item : input) {
            Material material = item.materialId() == null ? null
                : materials.findByIdAndTenantId(item.materialId(), user.getTenant().getId()).orElseThrow(() -> bad("Materiaalia ei löydy."));
            String description = item.description() != null && !item.description().isBlank() ? item.description().trim()
                : material != null ? (material.getSku() == null ? "" : material.getSku() + " ") + material.getName() : null;
            if (description == null) throw bad("Jokaisella rivillä pitää olla tuote tai kuvaus.");
            if (item.quantity() == null || item.quantity().signum() <= 0) throw bad("Määrän on oltava yli 0: " + description);
            if (item.unitPrice() != null && item.unitPrice().signum() < 0) throw bad("Hinta ei voi olla negatiivinen: " + description);
            OrderRows.Line row = new OrderRows.Line();
            row.setTenantId(user.getTenant().getId());
            row.setOrderId(order.getId());
            row.setPosition(position++);
            row.setMaterialId(material == null ? null : material.getId());
            row.setDescription(description.length() > 300 ? description.substring(0, 300) : description);
            row.setQuantity(item.quantity());
            row.setUnit(optional(item.unit(), 20, "Yksikkö"));
            row.setUnitPrice(item.unitPrice() != null ? item.unitPrice().setScale(2, RoundingMode.HALF_UP)
                : material != null ? material.getPurchasePrice() : null);
            lines.save(row);
        }
    }

    private OrderView view(OrderRows.Order order) {
        List<LineView> rows = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (OrderRows.Line row : lines.findByOrderIdOrderByPositionAsc(order.getId())) {
            BigDecimal sum = row.getUnitPrice() == null ? null : row.getQuantity().multiply(row.getUnitPrice()).setScale(2, RoundingMode.HALF_UP);
            if (sum != null) total = total.add(sum);
            rows.add(new LineView(row.getId(), row.getMaterialId(), row.getDescription(), row.getQuantity(), row.getUnit(), row.getUnitPrice(), sum));
        }
        PurchaseInvoice invoice = order.getPurchaseInvoiceId() == null ? null
            : purchaseInvoices.findById(order.getPurchaseInvoiceId()).orElse(null);
        BigDecimal invoiced = invoice == null ? null : invoice.getNetAmount();
        return new OrderView(order.getId(), order.getProjectId(), order.getNumber(), order.getSupplierName(), order.getSupplierEmail(),
            order.getDeliveryAddress(), order.getDeliveryDate(), order.getNotes(), order.getStatus(), total, rows,
            order.getPurchaseInvoiceId(), invoice == null ? null : invoice.getInvoiceNumber(), invoiced,
            invoiced == null ? null : invoiced.subtract(total), order.getCreatedByName(), order.getSentAt(), order.getReceivedAt(), order.getCreatedAt());
    }

    private String emailBody(User user, Project project, OrderRows.Order order, List<OrderRows.Line> rows) {
        String lineText = rows.stream().map((row) -> "- " + row.getDescription() + "  " + row.getQuantity().stripTrailingZeros().toPlainString()
            + (row.getUnit() == null ? "" : " " + row.getUnit())).collect(Collectors.joining("\n"));
        String company = user.getTenant().getName();
        return "Hei,\n\n" + company + " tilaa seuraavat:\n\n" + lineText + "\n\n"
            + "Tilausnumero: " + order.getNumber() + " (merkitkää laskuun)\n"
            + "Työmaa: " + project.getCode() + " " + project.getName() + "\n"
            + (order.getDeliveryAddress() == null ? "" : "Toimitusosoite: " + order.getDeliveryAddress() + "\n")
            + (order.getDeliveryDate() == null ? "" : "Toivottu toimituspäivä: " + order.getDeliveryDate().getDayOfMonth() + "." + order.getDeliveryDate().getMonthValue() + "." + order.getDeliveryDate().getYear() + "\n")
            + (order.getNotes() == null ? "" : "\n" + order.getNotes() + "\n")
            + "\nPyydämme vahvistamaan tilauksen vastaamalla tähän viestiin.\n\nYstävällisin terveisin\n"
            + (user.getFirstName() + " " + user.getLastName()).trim() + "\n" + company
            + (user.getEmail() == null ? "" : "\n" + user.getEmail());
    }

    private String nextNumber(Long tenantId) {
        long next = orders.findByTenantIdOrderByCreatedAtDesc(tenantId).stream().map(OrderRows.Order::getNumber)
            .filter((number) -> number.startsWith("TIL-")).map((number) -> number.substring(4).replaceAll("\\D", ""))
            .filter((digits) -> !digits.isEmpty() && digits.length() < 10).mapToLong(Long::parseLong).max().orElse(1000L) + 1;
        return "TIL-" + next;
    }

    private Project project(User user, Long projectId) {
        return projects.findByIdAndTenantId(projectId, user.getTenant().getId()).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Työtä ei löydy."));
    }

    private OrderRows.Order order(User user, Long projectId, Long orderId) {
        return orders.findById(orderId).filter((row) -> row.getProjectId().equals(projectId) && row.getTenantId().equals(user.getTenant().getId()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Tilausta ei löydy."));
    }

    private static void requireOffice(User user) {
        if (!user.getRole().actsForOthers()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tilaukset ovat toimiston tehtävä.");
    }

    private static String required(String value, int max, String field) {
        if (value == null || value.isBlank()) throw bad(field + " puuttuu.");
        if (value.trim().length() > max) throw bad(field + " on liian pitkä.");
        return value.trim();
    }

    private static String optional(String value, int max, String field) {
        return value == null || value.isBlank() ? null : required(value, max, field);
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
