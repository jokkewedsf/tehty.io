package com.erp.backend.publicapi;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.erp.backend.entities.Invoice;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.Quote;
import com.erp.backend.surveys.SurveyRows;

/** The webhook events and what each one carries. Ids match the public API's resources. */
@Component
public class WebhookEvents {

    private final Webhooks webhooks;

    public WebhookEvents(Webhooks webhooks) {
        this.webhooks = webhooks;
    }

    public void invoiceCreated(Invoice invoice) {
        webhooks.emit(invoice.getTenant().getId(), "invoice.created", invoice(invoice));
    }

    public void invoicePaid(Invoice invoice) {
        webhooks.emit(invoice.getTenant().getId(), "invoice.paid", invoice(invoice));
    }

    public void jobCompleted(Project project) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("jobId", project.getId());
        data.put("name", project.getName());
        data.put("customerId", project.getCustomer() == null ? null : project.getCustomer().getId());
        data.put("customerName", project.getClientName());
        data.put("siteAddress", project.getSiteAddress());
        webhooks.emit(project.getTenant().getId(), "job.completed", data);
    }

    public void quoteAccepted(Quote quote) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("quoteId", quote.getId());
        data.put("number", quote.getQuoteNumber());
        data.put("title", quote.getTitle());
        data.put("total", quote.getTotalAmount());
        data.put("customerId", quote.getCustomer() == null ? null : quote.getCustomer().getId());
        data.put("customerName", quote.getCustomer() == null ? null : quote.getCustomer().getName());
        webhooks.emit(quote.getTenant().getId(), "quote.accepted", data);
    }

    public void surveyAnswered(SurveyRows survey) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("surveyId", survey.getId());
        data.put("jobId", survey.getProjectId());
        data.put("stars", survey.getScore());
        data.put("recommend", survey.getRecommend());
        data.put("comment", survey.getComment());
        webhooks.emit(survey.getTenantId(), "survey.answered", data);
    }

    private static Map<String, Object> invoice(Invoice invoice) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("invoiceId", invoice.getId());
        data.put("number", invoice.getNumber());
        data.put("status", invoice.getStatus() == null ? null : invoice.getStatus().name());
        data.put("total", invoice.getTotal());
        data.put("dueDate", invoice.getDueDate() == null ? null : invoice.getDueDate().toString());
        data.put("customerId", invoice.getCustomer() == null ? null : invoice.getCustomer().getId());
        data.put("customerName", invoice.getCustomer() == null ? null : invoice.getCustomer().getName());
        data.put("jobId", invoice.getProject() == null ? null : invoice.getProject().getId());
        return data;
    }
}
