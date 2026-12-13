package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.erp.backend.entities.OutboxEmail;
import com.erp.backend.entities.ProvisioningRun;
import com.erp.backend.entities.Tenant;
import com.erp.backend.enums.Role;
import com.erp.backend.provisioning.ProvisioningService;
import com.erp.backend.provisioning.ProvisioningService.Request;
import com.erp.backend.repositories.OutboxEmailRepository;
import com.erp.backend.repositories.ProvisioningRunRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.UserRepository;
import com.erp.backend.services.AccountService;
import com.erp.backend.services.WorkTypeService;

/** Creating a customer company: one flow, idempotent, logged. */
@SpringBootTest(properties = {"app.base-domain=tehty.test", "app.email.send-interval=PT1H"})
class ProvisioningTest {

    private static final String PASSWORD = "salasana-123";

    @Autowired private ProvisioningService provisioning;
    @Autowired private TenantRepository tenants;
    @Autowired private UserRepository users;
    @Autowired private OutboxEmailRepository outbox;
    @Autowired private ProvisioningRunRepository runs;
    @Autowired private AccountService accounts;
    @Autowired private WorkTypeService workTypes;

    @Test
    void createsTheCompanyOwnerDefaultsAddressAndWelcomeEmail() {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        String email = "omistaja-" + unique + "@example.fi";
        ProvisioningService.Result result = provisioning.provision(new Request("key-" + unique,
            "Lämpö ja Vesi " + unique + " Oy", "0112038-9", null, "Olli", "Omistaja", email, PASSWORD));

        Tenant tenant = tenants.findById(result.tenantId()).orElseThrow();
        assertThat(tenant.getSubdomain()).isEqualTo("lampo-ja-vesi-" + unique);
        assertThat(result.url()).isEqualTo("https://lampo-ja-vesi-" + unique + ".tehty.test");
        assertThat(users.findWithTenantByEmail(email).orElseThrow().getRole()).isEqualTo(Role.OWNER);
        assertThat(workTypes.findByTenant(tenant.getId())).isNotEmpty();

        OutboxEmail welcome = outbox.findByRecipientOrderById(email).get(0);
        assertThat(welcome.getSubject()).contains("Tervetuloa");
        assertThat(welcome.getBody()).contains(result.url()).doesNotContain(PASSWORD);

        ProvisioningRun run = runs.findByIdempotencyKey("key-" + unique).orElseThrow();
        assertThat(run.getStatus()).isEqualTo(ProvisioningRun.Status.COMPLETED);
        assertThat(run.getSteps()).contains("company created", "owner created", "welcome email queued");
    }

    @Test
    void repeatingARequestReturnsTheFirstCompany() {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        Request request = new Request("repeat-" + unique, "Toisto " + unique + " Oy", "0112038-9", null,
            "Tiina", "Toisto", "toisto-" + unique + "@example.fi", PASSWORD);
        ProvisioningService.Result first = provisioning.provision(request);
        ProvisioningService.Result second = provisioning.provision(request);

        assertThat(second.tenantId()).isEqualTo(first.tenantId());
        assertThat(second.repeated()).isTrue();
        assertThat(outbox.findByRecipientOrderById("toisto-" + unique + "@example.fi")).hasSize(1);
    }

    @Test
    void withoutAPasswordTheOwnerIsInvitedToChooseOne() {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        String email = "kutsuttu-" + unique + "@example.fi";
        ProvisioningService.Result result = provisioning.provision(new Request("invite-" + unique,
            "Kutsu " + unique + " Oy", "0112038-9", "kutsu-" + unique, "Kaisa", "Kutsuttu", email, null));

        assertThat(result.ownerUserId()).isNull();
        assertThat(result.slug()).isEqualTo("kutsu-" + unique);
        assertThat(outbox.findByRecipientOrderById(email).get(0).getBody())
            .contains("https://kutsu-" + unique + ".tehty.test/kutsu/?token=" + result.ownerInviteToken());

        accounts.acceptInvite(result.ownerInviteToken(), PASSWORD);
        assertThat(users.findWithTenantByEmail(email).orElseThrow().getRole()).isEqualTo(Role.OWNER);
    }

    @Test
    void aFailedRunIsLoggedLeavesNothingBehindAndCanBeRetried() {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        String name = "Virhe " + unique + " Oy";
        Request broken = new Request("fail-" + unique, name, "0112038-8", null, "Ville", "Virhe",
            "virhe-" + unique + "@example.fi", PASSWORD);
        assertThatThrownBy(() -> provisioning.provision(broken)).hasMessage("Y-tunnus ei ole kelvollinen");

        ProvisioningRun failed = runs.findByIdempotencyKey("fail-" + unique).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(ProvisioningRun.Status.FAILED);
        assertThat(failed.getError()).contains("Y-tunnus");
        assertThat(tenants.existsByNameIgnoreCase(name)).isFalse();

        ProvisioningService.Result retried = provisioning.provision(new Request("fail-" + unique, name, "0112038-9", null,
            "Ville", "Virhe", "virhe-" + unique + "@example.fi", PASSWORD));
        assertThat(tenants.findById(retried.tenantId())).isPresent();
        assertThat(runs.findByIdempotencyKey("fail-" + unique).orElseThrow().getStatus()).isEqualTo(ProvisioningRun.Status.COMPLETED);
    }

    @Test
    void addressesAreUniqueAndReservedNamesAreRefused() {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        ProvisioningService.Result first = provisioning.provision(new Request("same-1-" + unique, "Sama " + unique + " Oy",
            "0112038-9", null, "Aa", "Bb", "sama1-" + unique + "@example.fi", PASSWORD));
        ProvisioningService.Result second = provisioning.provision(new Request("same-2-" + unique, "Sama " + unique + " Ky",
            "0112038-9", null, "Aa", "Bb", "sama2-" + unique + "@example.fi", PASSWORD));
        assertThat(first.slug()).isEqualTo("sama-" + unique);
        assertThat(second.slug()).isEqualTo("sama-" + unique + "-2");

        assertThatThrownBy(() -> provisioning.provision(new Request("reserved-" + unique, "Varattu " + unique + " Oy",
            "0112038-9", "admin", "Aa", "Bb", "varattu-" + unique + "@example.fi", PASSWORD))).hasMessage("Osoite on varattu");
    }
}
