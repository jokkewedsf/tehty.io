package com.erp.backend;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.erp.backend.provisioning.ProvisioningService;
import com.erp.backend.tenancy.DnsTxtLookup;

/** Each company has its own address, <slug>.tehty.test here, and its logins work only there. */
@SpringBootTest(properties = {"app.base-domain=tehty.test", "app.email.send-interval=PT1H"})
@AutoConfigureMockMvc
class HostRoutingTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String PASSWORD = "salasana-123";

    @Autowired private MockMvc mockMvc;
    @Autowired private ProvisioningService provisioning;
    @MockitoBean private DnsTxtLookup dns;

    private String unique;
    private Company a;
    private Company b;

    record Company(String slug, String email) {
        String host() {
            return slug + ".tehty.test";
        }
    }

    @BeforeEach
    void twoCompanies() {
        unique = UUID.randomUUID().toString().substring(0, 8);
        a = company("Alfa " + unique);
        b = company("Beta " + unique);
    }

    @Test
    void theAddressTellsWhichCompanyItIs() throws Exception {
        mockMvc.perform(at(get("/api/v1/auth/tenant"), a.host()))
            .andExpect(jsonPath("$.kind").value("TENANT"))
            .andExpect(jsonPath("$.name").value("Alfa " + unique + " Oy"));
        mockMvc.perform(at(get("/api/v1/auth/tenant"), "tehty.test")).andExpect(jsonPath("$.kind").value("ROOT"));
        mockMvc.perform(at(get("/api/v1/auth/tenant"), "ei-ole-" + unique + ".tehty.test")).andExpect(jsonPath("$.kind").value("UNKNOWN"));
        mockMvc.perform(at(get("/api/v1/customers"), "ei-ole-" + unique + ".tehty.test"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.message").value("Tässä osoitteessa ei ole yritystä"));
    }

    @Test
    void usersLogInOnlyAtTheirOwnCompanysAddress() throws Exception {
        login(a.host(), a.email()).andExpect(status().isOk()).andExpect(jsonPath("$.url").value("https://" + a.host()));
        login(a.host(), b.email()).andExpect(status().isUnauthorized());
        login("tehty.test", b.email()).andExpect(status().isOk());

        String tokenB = token("tehty.test", b.email());
        mockMvc.perform(at(get("/api/v1/customers"), a.host()).header("Authorization", "Bearer " + tokenB))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.message").value("Tunnus kuuluu toiseen yritykseen. Kirjaudu oman yrityksesi osoitteessa."));
        mockMvc.perform(at(get("/api/v1/customers"), b.host()).header("Authorization", "Bearer " + tokenB))
            .andExpect(status().isOk());
    }

    @Test
    void newCompaniesAreCreatedOnlyAtTheServicesOwnAddress() throws Exception {
        mockMvc.perform(at(post("/api/v1/auth/signup"), a.host()).contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Gamma " + unique + " Oy", "businessId", "0112038-9",
                    "firstName", "G", "lastName", "G", "email", "g-" + unique + "@example.fi", "password", PASSWORD))))
            .andExpect(status().isBadRequest());
    }

    @Test
    void aSignUpRepeatedWithTheSameKeyReturnsTheSameCompany() throws Exception {
        String body = JSON.writeValueAsString(Map.of("companyName", "Delta " + unique + " Oy", "businessId", "0112038-9",
            "firstName", "D", "lastName", "D", "email", "d-" + unique + "@example.fi", "password", PASSWORD));
        JsonNode first = JSON.readTree(mockMvc.perform(at(post("/api/v1/auth/signup"), "tehty.test")
                .header("Idempotency-Key", unique).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        mockMvc.perform(at(post("/api/v1/auth/signup"), "tehty.test")
                .header("Idempotency-Key", unique).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.tenantId").value(first.get("tenantId").asLong()))
            .andExpect(jsonPath("$.slug").value("delta-" + unique));
    }

    @Test
    void theOwnerCanChangeTheAddressAndTheOldOneRedirects() throws Exception {
        String token = token(a.host(), a.email());
        String newSlug = "uusi-" + unique;
        mockMvc.perform(at(put("/api/v1/admin/address"), a.host()).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"slug\": \"" + newSlug + "\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.url").value("https://" + newSlug + ".tehty.test"));

        mockMvc.perform(at(get("/tyot/"), a.host()).queryParam("x", "1"))
            .andExpect(status().isMovedPermanently())
            .andExpect(header().string("Location", "https://" + newSlug + ".tehty.test/tyot/?x=1"));
        login(newSlug + ".tehty.test", a.email()).andExpect(status().isOk());

        // Another company's address, or a reserved name, cannot be taken.
        mockMvc.perform(at(put("/api/v1/admin/address"), newSlug + ".tehty.test").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"slug\": \"" + b.slug() + "\"}"))
            .andExpect(status().isConflict());
        mockMvc.perform(at(put("/api/v1/admin/address"), newSlug + ".tehty.test").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"slug\": \"www\"}"))
            .andExpect(status().isBadRequest());
        // Nor can the old address be taken by someone else while it redirects.
        String tokenB = token(b.host(), b.email());
        mockMvc.perform(at(put("/api/v1/admin/address"), b.host()).header("Authorization", "Bearer " + tokenB)
                .contentType(MediaType.APPLICATION_JSON).content("{\"slug\": \"" + a.slug() + "\"}"))
            .andExpect(status().isConflict());
    }

    @Test
    void aCustomDomainWorksOnceItsDnsRecordIsFound() throws Exception {
        String token = token(a.host(), a.email());
        // Own domains are a Yritys feature (docs/PRICING.md).
        mockMvc.perform(at(put("/api/v1/billing/plan"), a.host()).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"plan\": \"YRITYS\"}"))
            .andExpect(status().isOk());
        String domain = "app." + unique + ".example.fi";
        JsonNode added = JSON.readTree(mockMvc.perform(at(post("/api/v1/admin/domains"), a.host())
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"domain\": \"https://" + domain + "/\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.domain").value(domain))
            .andExpect(jsonPath("$.verified").value(false))
            .andExpect(jsonPath("$.txtName").value("_kentta." + domain))
            .andExpect(jsonPath("$.cnameTarget").value(a.host()))
            .andReturn().getResponse().getContentAsString());
        String verify = "/api/v1/admin/domains/" + added.get("id").asLong() + "/verify";

        // Unverified: the domain is not the company's yet.
        mockMvc.perform(at(get("/api/v1/auth/tenant"), domain)).andExpect(jsonPath("$.kind").value("ROOT"));
        when(dns.txt(anyString())).thenReturn(List.of());
        mockMvc.perform(at(post(verify), a.host()).header("Authorization", "Bearer " + token)).andExpect(status().isConflict());

        when(dns.txt("_kentta." + domain)).thenReturn(List.of(added.get("txtValue").asText()));
        mockMvc.perform(at(post(verify), a.host()).header("Authorization", "Bearer " + token))
            .andExpect(status().isOk()).andExpect(jsonPath("$.verified").value(true));
        mockMvc.perform(at(get("/api/v1/auth/tenant"), domain)).andExpect(jsonPath("$.name").value("Alfa " + unique + " Oy"));
        login(domain, a.email()).andExpect(status().isOk());
        login(domain, b.email()).andExpect(status().isUnauthorized());

        // The service's own addresses cannot be claimed as a custom domain.
        mockMvc.perform(at(post("/api/v1/admin/domains"), a.host()).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"domain\": \"" + b.host() + "\"}"))
            .andExpect(status().isBadRequest());
    }

    private Company company(String name) {
        String email = name.toLowerCase().replace(' ', '-') + "@example.fi";
        ProvisioningService.Result result = provisioning.provision(new ProvisioningService.Request(
            "host-" + name, name + " Oy", "0112038-9", null, "Etu", "Suku", email, PASSWORD));
        return new Company(result.slug(), email);
    }

    private org.springframework.test.web.servlet.ResultActions login(String host, String email) throws Exception {
        return mockMvc.perform(at(post("/api/v1/auth/login"), host).contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("email", email, "password", PASSWORD))));
    }

    private String token(String host, String email) throws Exception {
        return JSON.readTree(login(host, email).andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
            .get("token").asText();
    }

    private static MockHttpServletRequestBuilder at(MockHttpServletRequestBuilder request, String host) {
        return request.with(servletRequest -> {
            servletRequest.setServerName(host);
            return servletRequest;
        });
    }
}
