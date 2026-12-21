package com.erp.backend.clock;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.erp.backend.push.PushService;
import com.erp.backend.tenancy.TenantScope;

/**
 * Reminds people whose work clock has run over ten hours (a forgotten Lopeta), once, by push. Apart
 * from the clock's API, which only signed-in people may call.
 */
@Component
public class ClockReminder {

    static final Duration REMIND_AFTER = Duration.ofHours(10);

    private final WorkClockRepository clocks;
    private final PushService push;

    public ClockReminder(WorkClockRepository clocks, PushService push) {
        this.clocks = clocks;
        this.push = push;
    }

    @Scheduled(cron = "${app.clock.remind-cron:0 */30 * * * *}")
    public void remindForgotten() {
        TenantScope.asSystem(() -> {
            Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
            for (WorkClock.Row row : clocks.findAll()) {
                if (row.getRemindedAt() != null || row.getStartedAt().plus(REMIND_AFTER).isAfter(now)) continue;
                try {
                    push.notify(row.getTenantId(), List.of(row.getUserId()), "Työaika käynnissä yli 10 h",
                        "Muista lopettaa työaika Kentässä. Voit korjata loppuajan tunneista.", Map.of("type", "clock"));
                } catch (RuntimeException e) {
                    // A failed push does not stop the others; it is tried again next time.
                    continue;
                }
                row.setRemindedAt(now);
                clocks.save(row);
            }
            return null;
        });
    }
}
