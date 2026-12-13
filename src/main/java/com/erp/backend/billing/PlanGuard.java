package com.erp.backend.billing;

import java.util.List;
import java.util.regex.Pattern;

import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.erp.backend.entities.User;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Refuses changes to features outside the company's plan (HTTP 402). Reading is always allowed, so a
 * company that moves to a smaller plan still sees everything it saved. The rules are by API path, so
 * one list here covers every endpoint of a feature.
 */
@Configuration
public class PlanGuard implements WebMvcConfigurer {

    private record Rule(Pattern path, Plan.Feature feature) {
    }

    private static final List<Rule> RULES = List.of(
        rule("/api/purchase-invoices(/.*)?", Plan.Feature.PURCHASES),
        rule("/api/projects/\\d+/budget-lines(/.*)?", Plan.Feature.PURCHASES),
        rule("/api/projects/\\d+/(timesheets|materials)/\\d+/budget-line", Plan.Feature.PURCHASES),
        rule("/api/projects/\\d+/purchase-orders(/.*)?", Plan.Feature.PURCHASE_ORDERS),
        rule("/api/projects/\\d+/instalments(/.*)?", Plan.Feature.CONTRACT_BILLING),
        rule("/api/projects/\\d+/billing", Plan.Feature.CONTRACT_BILLING),
        rule("/api/form-templates(/.*)?", Plan.Feature.OWN_FORMS),
        rule("/api/calendar/connections/[a-z]+/start", Plan.Feature.CALENDAR_SYNC),
        rule("/api/admin/domains(/.*)?", Plan.Feature.CUSTOM_DOMAIN));
    private static final Pattern NEW_BOARD = Pattern.compile("/api/boards");

    private final Plans plans;
    private final JdbcTemplate jdbc;

    public PlanGuard(Plans plans, JdbcTemplate jdbc) {
        this.plans = plans;
        this.jdbc = jdbc;
    }

    private static Rule rule(String regex, Plan.Feature feature) {
        return new Rule(Pattern.compile(regex), feature);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                String method = request.getMethod();
                Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                if (auth == null || !(auth.getPrincipal() instanceof User user) || user.getTenant() == null) return true;
                String path = request.getRequestURI().substring(request.getContextPath().length()).replaceFirst("^/api/v1/", "/api/");
                Plans.State state = plans.of(user.getTenant());
                // The map is a view in itself, so it is locked for reading too.
                if (path.startsWith("/api/map/") && !path.equals("/api/map/config") && !state.has(Plan.Feature.MAP)) throw Plans.locked(Plan.Feature.MAP);
                if (method.equals("GET") || method.equals("HEAD") || method.equals("OPTIONS")) return true;
                for (Rule rule : RULES) {
                    if (rule.path().matcher(path).matches() && !state.has(rule.feature())) throw Plans.locked(rule.feature());
                }
                if (method.equals("POST") && NEW_BOARD.matcher(path).matches() && !state.has(Plan.Feature.BOARDS)) {
                    Integer boards = jdbc.queryForObject("select count(*) from boards where tenant_id = ?", Integer.class, user.getTenant().getId());
                    if (boards != null && boards >= 1) throw Plans.locked(Plan.Feature.BOARDS);
                }
                return true;
            }
        }).addPathPatterns("/api/**");
    }
}
