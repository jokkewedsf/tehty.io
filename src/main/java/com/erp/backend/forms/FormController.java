package com.erp.backend.forms;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.config.CurrentTenant;
import com.erp.backend.entities.User;

/** Form templates and forms on jobs. Rules are in Forms. */
@RestController
public class FormController {

    private final Forms forms;
    private final CurrentTenant currentTenant;

    public FormController(Forms forms, CurrentTenant currentTenant) {
        this.forms = forms;
        this.currentTenant = currentTenant;
    }

    public record Start(String templateKey) {
    }

    @GetMapping("/api/form-templates")
    public List<Forms.TemplateView> templates() {
        return forms.templates(user());
    }

    @PostMapping("/api/form-templates")
    @ResponseStatus(HttpStatus.CREATED)
    public Forms.TemplateView createTemplate(@RequestBody Forms.TemplateInput input) {
        return forms.saveTemplate(user(), null, input);
    }

    @PutMapping("/api/form-templates/{id}")
    public Forms.TemplateView updateTemplate(@PathVariable Long id, @RequestBody Forms.TemplateInput input) {
        return forms.saveTemplate(user(), id, input);
    }

    @DeleteMapping("/api/form-templates/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archiveTemplate(@PathVariable Long id) {
        forms.archiveTemplate(user(), id);
    }

    @GetMapping("/api/projects/{projectId}/forms")
    public List<Forms.FormView> jobForms(@PathVariable Long projectId) {
        return forms.forms(user(), projectId);
    }

    @PostMapping("/api/projects/{projectId}/forms")
    @ResponseStatus(HttpStatus.CREATED)
    public Forms.FormView start(@PathVariable Long projectId, @RequestBody Start request) {
        return forms.start(user(), projectId, request.templateKey());
    }

    @PutMapping("/api/projects/{projectId}/forms/{formId}")
    public Forms.FormView save(@PathVariable Long projectId, @PathVariable Long formId, @RequestBody Map<String, Object> values) {
        return forms.save(user(), projectId, formId, values);
    }

    @PostMapping("/api/projects/{projectId}/forms/{formId}/complete")
    public Forms.FormView complete(@PathVariable Long projectId, @PathVariable Long formId) {
        return forms.complete(user(), projectId, formId);
    }

    @PostMapping("/api/projects/{projectId}/forms/{formId}/reopen")
    public Forms.FormView reopen(@PathVariable Long projectId, @PathVariable Long formId) {
        return forms.reopen(user(), projectId, formId);
    }

    @DeleteMapping("/api/projects/{projectId}/forms/{formId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long projectId, @PathVariable Long formId) {
        forms.delete(user(), projectId, formId);
    }

    private User user() {
        return currentTenant.requireUser();
    }
}
