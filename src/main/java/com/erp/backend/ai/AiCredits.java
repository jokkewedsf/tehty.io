package com.erp.backend.ai;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.billing.Plan;
import com.erp.backend.billing.Plans;
import com.erp.backend.entities.Tenant;

/**
 * AI credits (docs/PRICING.md). Each month a company's plan includes credits; after them, bought
 * packs are used, then automatic top-up up to the owner's ceiling. A draft is never made without
 * credits to pay for it. Only finished drafts use credits; the euro cost of every call is still
 * logged in ai_runs, so the platform sees its margin.
 */
@Service
public class AiCredits {

    private static final ZoneId FINLAND = ZoneId.of("Europe/Helsinki");

    public record Balance(int included, int used, int packBalance, boolean topupEnabled, BigDecimal topupCeilingEur, BigDecimal topupUsedEur,
                          int available) {
    }

    private final JdbcTemplate jdbc;
    private final Plans plans;

    public AiCredits(JdbcTemplate jdbc, Plans plans) {
        this.jdbc = jdbc;
        this.plans = plans;
    }

    public Balance balance(Tenant tenant) {
        long tenantId = tenant.getId();
        int included = plans.of(tenant).aiCredits();
        int used = sumInt("select coalesce(sum(credits), 0) from ai_runs where tenant_id = ? and created_at >= ?", tenantId, monthStart());
        int packs = sumInt("select coalesce(sum(credits), 0) from ai_credit_ledger where tenant_id = ? and kind = 'PACK'", tenantId)
            - sumInt("select coalesce(sum(credits), 0) from ai_credit_ledger where tenant_id = ? and kind = 'PACK_USE'", tenantId);
        BigDecimal topupUsed = jdbc.queryForObject("select coalesce(sum(amount_eur), 0) from ai_credit_ledger where tenant_id = ? and kind = 'TOPUP' and created_at >= ?",
            BigDecimal.class, tenantId, monthStart());
        BigDecimal ceiling = tenant.getAiTopupCeilingEur() == null ? BigDecimal.ZERO : tenant.getAiTopupCeilingEur();
        int topupRoom = tenant.isAiTopupEnabled()
            ? ceiling.subtract(topupUsed).max(BigDecimal.ZERO).divide(Plan.AI_TOPUP_PRICE_PER_CREDIT, 0, RoundingMode.DOWN).intValue() : 0;
        int available = Math.max(0, included - used) + Math.max(0, packs) + topupRoom;
        return new Balance(included, used, Math.max(0, packs), tenant.isAiTopupEnabled(), tenant.getAiTopupCeilingEur(), topupUsed.setScale(2, RoundingMode.HALF_UP), available);
    }

    /** Refuses the draft before the call if the company cannot pay for it. */
    public void check(Tenant tenant, int credits) {
        if (credits <= 0) return;
        Balance balance = balance(tenant);
        if (balance.available() < credits) {
            String why = plans.of(tenant).trialExpired() ? "Kokeilu on päättynyt: valitse paketti, niin tekoäly on taas käytössä."
                : "Tämän kuun tekoälyluonnokset on käytetty. Osta lisäpaketti tai ota automaattinen lisäys käyttöön (Asetukset > Paketti).";
            throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED, why);
        }
    }

    /** Records what a finished draft used: first the month's credits, then packs, then top-up. */
    public void charge(Tenant tenant, long runId, int credits, String userName) {
        if (credits <= 0) return;
        Balance before = balance(tenant);
        int fromMonth = Math.min(credits, Math.max(0, before.included() - before.used()));
        int rest = credits - fromMonth;
        int fromPacks = Math.min(rest, before.packBalance());
        rest -= fromPacks;
        Timestamp now = Timestamp.from(Instant.now());
        if (fromPacks > 0) {
            jdbc.update("insert into ai_credit_ledger (tenant_id, kind, credits, amount_eur, run_id, created_by_name, created_at) values (?, 'PACK_USE', ?, 0, ?, ?, ?)",
                tenant.getId(), fromPacks, runId, userName, now);
        }
        if (rest > 0) {
            jdbc.update("insert into ai_credit_ledger (tenant_id, kind, credits, amount_eur, run_id, created_by_name, created_at) values (?, 'TOPUP', ?, ?, ?, ?, ?)",
                tenant.getId(), rest, Plan.AI_TOPUP_PRICE_PER_CREDIT.multiply(BigDecimal.valueOf(rest)), runId, userName, now);
        }
    }

    public void buyPack(Tenant tenant, String userName) {
        jdbc.update("insert into ai_credit_ledger (tenant_id, kind, credits, amount_eur, created_by_name, created_at) values (?, 'PACK', ?, ?, ?, ?)",
            tenant.getId(), Plan.AI_PACK_CREDITS, Plan.AI_PACK_PRICE, userName, Timestamp.from(Instant.now()));
    }

    static Timestamp monthStart() {
        return Timestamp.from(LocalDate.now(FINLAND).withDayOfMonth(1).atStartOfDay(FINLAND).toInstant());
    }

    private int sumInt(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }
}
