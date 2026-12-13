package com.erp.backend.billing;

import java.time.Instant;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.Tenant;

/** The plan a company is on right now: an expired trial keeps Perus features and has no AI credits. */
@Service
public class Plans {

    public record State(Plan plan, boolean trialExpired, Instant trialEndsAt) {

        public boolean has(Plan.Feature feature) {
            return !trialExpired && plan.has(feature);
        }

        public int aiCredits() {
            return trialExpired ? 0 : plan.aiCredits();
        }

        public String label() {
            return trialExpired ? "Kokeilu päättynyt" : plan.label();
        }
    }

    public State of(Tenant tenant) {
        if (tenant.isDemo()) return new State(Plan.DEMO, false, null);
        Plan plan = Plan.of(tenant.getPlan());
        boolean expired = plan == Plan.TRIAL && tenant.getTrialEndsAt() != null && tenant.getTrialEndsAt().isBefore(Instant.now());
        return new State(plan, expired, tenant.getTrialEndsAt());
    }

    /** 402 with a message that names the plan that has the feature. */
    public void require(Tenant tenant, Plan.Feature feature) {
        if (!of(tenant).has(feature)) throw locked(feature);
    }

    public static ResponseStatusException locked(Plan.Feature feature) {
        return new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED,
            feature.label() + " kuuluu " + Plan.cheapestWith(feature).label() + "-pakettiin. Voit katsoa tallennettuja tietoja, mutta muutokset vaativat paketin vaihdon (Asetukset > Paketti).");
    }
}
