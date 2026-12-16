package com.erp.backend.workforce;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.TimesheetEntry;
import com.erp.backend.entities.User;
import com.erp.backend.enums.Role;
import com.erp.backend.enums.TimesheetStatus;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.TimesheetEntryRepository;
import com.erp.backend.repositories.UserRepository;
import com.erp.backend.services.AuditService;

/**
 * Working time beyond logged hours (Tunnit): absences, expense claims, the hour balance against each
 * person's daily target, and pay details. Field workers add their own (they wait for approval); the
 * office adds for anyone and approves. Pay details are for the owner and the office only.
 */
@Service
public class Workforce {

    public static final Map<String, String> ABSENCE_KINDS = labels(
        "SICK", "Sairauspoissaolo", "CHILD_SICK", "Lapsen sairaus", "HOLIDAY", "Vuosiloma",
        "TIME_OFF", "Vapaa (pekkas/liukuma)", "UNPAID", "Palkaton vapaa", "OTHER", "Muu poissaolo");
    public static final Map<String, String> EXPENSE_KINDS = labels(
        "KM", "Kilometrikorvaus", "DAILY_FULL", "Kokopäiväraha", "DAILY_PARTIAL", "Osapäiväraha", "MEAL", "Ateriakorvaus", "RECEIPT", "Kuitti (oma osto)");

    /** The Finnish Tax Administration's 2025 tax-free amounts; each company checks and updates them yearly. */
    static final BigDecimal DEFAULT_KM = new BigDecimal("0.520");
    static final BigDecimal DEFAULT_DAILY_FULL = new BigDecimal("51.00");
    static final BigDecimal DEFAULT_DAILY_PARTIAL = new BigDecimal("24.00");
    static final BigDecimal DEFAULT_MEAL = new BigDecimal("13.25");

    public record AbsenceInput(Long userId, String kind, LocalDate startDate, LocalDate endDate, BigDecimal hoursPerDay, String note) {
    }

    public record ExpenseInput(Long userId, Long projectId, LocalDate date, String kind, BigDecimal quantity, BigDecimal amount, String description, String route) {
    }

    public record AbsenceView(Long id, Long userId, String userName, String kind, String kindLabel, LocalDate startDate, LocalDate endDate, int workdays,
                              BigDecimal hours, String note, String status, String createdByName, String decidedByName) {
    }

    public record ExpenseView(Long id, Long userId, String userName, Long projectId, String projectName, LocalDate date, String kind, String kindLabel,
                              BigDecimal quantity, BigDecimal unitPrice, BigDecimal amount, String description, String route, String status,
                              String createdByName, String decidedByName) {
    }

    public record Balance(Long userId, LocalDate from, LocalDate to, BigDecimal dailyHours, int workdays, int absenceDays,
                          BigDecimal target, BigDecimal worked, BigDecimal balance, BigDecimal expenses) {
    }

    public record PayView(Long userId, String name, String email, String role, String employeeNumber, BigDecimal hourlyWage, BigDecimal hourlyCost,
                          BigDecimal dailyHours, String wageGroup, String taxNumber) {
    }

    public record PayInput(String employeeNumber, BigDecimal hourlyWage, BigDecimal hourlyCost, BigDecimal dailyHours, String wageGroup, String taxNumber) {
    }

    public record RatesView(BigDecimal kmRate, BigDecimal dailyFull, BigDecimal dailyPartial, BigDecimal meal) {
    }

    private final AbsenceRepository absences;
    private final ExpenseRepository expenses;
    private final PayRepository pay;
    private final RatesRepository rates;
    private final UserRepository users;
    private final ProjectRepository projects;
    private final TimesheetEntryRepository hours;
    private final AuditService audit;

    public Workforce(AbsenceRepository absences, ExpenseRepository expenses, PayRepository pay, RatesRepository rates, UserRepository users,
                     ProjectRepository projects, TimesheetEntryRepository hours, AuditService audit) {
        this.absences = absences;
        this.expenses = expenses;
        this.pay = pay;
        this.rates = rates;
        this.users = users;
        this.projects = projects;
        this.hours = hours;
        this.audit = audit;
    }

    // ---- absences ----

    @Transactional(readOnly = true)
    public List<AbsenceView> absences(User user, Long userId, LocalDate from, LocalDate to) {
        Long who = scope(user, userId);
        Map<Long, String> names = names(user);
        return absences.findByTenantId(tenantOf(user)).stream()
            .filter((a) -> who == null || a.getUserId().equals(who))
            .filter((a) -> overlaps(a.getStartDate(), a.getEndDate(), from, to))
            .sorted(Comparator.comparing(WorkforceRows.Absence::getStartDate))
            .map((a) -> view(a, names)).toList();
    }

    @Transactional
    public AbsenceView addAbsence(User user, AbsenceInput input) {
        requireWriter(user);
        Long who = target(user, input.userId());
        if (!enabled(kindsOf(tenantOf(user)).absences(), input.kind())) throw bad("Valitse poissaolon syy.");
        if (input.startDate() == null || input.endDate() == null || input.endDate().isBefore(input.startDate())) throw bad("Tarkista poissaolon päivät.");
        if (input.startDate().plusDays(366).isBefore(input.endDate())) throw bad("Poissaolo voi olla enintään vuoden.");
        if (input.hoursPerDay() != null && (input.hoursPerDay().signum() <= 0 || input.hoursPerDay().compareTo(new BigDecimal("24")) > 0)) throw bad("Tunnit päivässä 0–24.");
        WorkforceRows.Absence absence = new WorkforceRows.Absence();
        absence.setTenantId(tenantOf(user));
        absence.setUserId(who);
        absence.setKind(input.kind());
        absence.setStartDate(input.startDate());
        absence.setEndDate(input.endDate());
        absence.setHoursPerDay(input.hoursPerDay());
        absence.setNote(clean(input.note(), 500));
        absence.setCreatedByName(name(user));
        if (user.getRole().actsForOthers()) {
            absence.setStatus("APPROVED");
            absence.setDecidedByName(name(user));
        }
        absences.save(absence);
        audit.record("absence.add", "Absence", absence.getId(), absence.getKind() + " " + absence.getStartDate() + "–" + absence.getEndDate());
        return view(absence, names(user));
    }

    @Transactional
    public AbsenceView decideAbsence(User user, long id, boolean approve) {
        requireOffice(user);
        WorkforceRows.Absence absence = absences.findById(id).filter((a) -> a.getTenantId().equals(tenantOf(user))).orElseThrow(() -> notFound("Poissaoloa ei löydy."));
        absence.setStatus(approve ? "APPROVED" : "REJECTED");
        absence.setDecidedByName(name(user));
        audit.record(approve ? "absence.approve" : "absence.reject", "Absence", id, absence.getKind());
        return view(absences.save(absence), names(user));
    }

    @Transactional
    public void deleteAbsence(User user, long id) {
        requireWriter(user);
        WorkforceRows.Absence absence = absences.findById(id).filter((a) -> a.getTenantId().equals(tenantOf(user))).orElseThrow(() -> notFound("Poissaoloa ei löydy."));
        if (!user.getRole().actsForOthers() && (!absence.getUserId().equals(user.getId()) || !"PENDING".equals(absence.getStatus()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Voit poistaa vain oman, hyväksymättömän poissaolon.");
        }
        absences.delete(absence);
        audit.record("absence.delete", "Absence", id, absence.getKind());
    }

    // ---- expense claims ----

    @Transactional(readOnly = true)
    public List<ExpenseView> expenses(User user, Long userId, LocalDate from, LocalDate to) {
        Long who = scope(user, userId);
        Map<Long, String> names = names(user);
        Map<Long, String> jobs = new HashMap<>();
        return expenses.findByTenantId(tenantOf(user)).stream()
            .filter((e) -> who == null || e.getUserId().equals(who))
            .filter((e) -> (from == null || !e.getClaimDate().isBefore(from)) && (to == null || !e.getClaimDate().isAfter(to)))
            .sorted(Comparator.comparing(WorkforceRows.Expense::getClaimDate))
            .map((e) -> view(e, names, jobs)).toList();
    }

    @Transactional
    public ExpenseView addExpense(User user, ExpenseInput input) {
        requireWriter(user);
        Long who = target(user, input.userId());
        if (!enabled(kindsOf(tenantOf(user)).expenses(), input.kind())) throw bad("Valitse korvauksen laji.");
        if (input.date() == null) throw bad("Anna päivä.");
        RatesView r = rates(user);
        BigDecimal quantity;
        BigDecimal unit;
        switch (input.kind()) {
            case "KM" -> {
                quantity = positive(input.quantity(), "Anna ajetut kilometrit.");
                if (quantity.compareTo(new BigDecimal("5000")) > 0) throw bad("Kilometrejä on liikaa yhdelle päivälle.");
                unit = r.kmRate();
                if (clean(input.route(), 300) == null) throw bad("Kirjoita reitti, esim. Tampere – Nokia – Tampere.");
            }
            case "DAILY_FULL", "DAILY_PARTIAL", "MEAL" -> {
                quantity = input.quantity() == null ? BigDecimal.ONE : positive(input.quantity(), "Anna päivien määrä.");
                unit = "DAILY_FULL".equals(input.kind()) ? r.dailyFull() : "DAILY_PARTIAL".equals(input.kind()) ? r.dailyPartial() : r.meal();
            }
            default -> {
                quantity = BigDecimal.ONE;
                unit = positive(input.amount(), "Anna kuitin summa.");
                if (clean(input.description(), 500) == null) throw bad("Kirjoita, mitä ostit.");
            }
        }
        Long projectId = input.projectId();
        if (projectId != null) projects.findByIdAndTenantId(projectId, tenantOf(user)).orElseThrow(() -> notFound("Työtä ei löydy."));
        WorkforceRows.Expense expense = new WorkforceRows.Expense();
        expense.setTenantId(tenantOf(user));
        expense.setUserId(who);
        expense.setProjectId(projectId);
        expense.setClaimDate(input.date());
        expense.setKind(input.kind());
        expense.setQuantity(quantity.setScale(2, RoundingMode.HALF_UP));
        expense.setUnitPrice(unit.setScale(2, RoundingMode.HALF_UP));
        expense.setAmount(quantity.multiply(unit).setScale(2, RoundingMode.HALF_UP));
        expense.setDescription(clean(input.description(), 500));
        expense.setRoute(clean(input.route(), 300));
        expense.setCreatedByName(name(user));
        if (user.getRole().actsForOthers()) {
            expense.setStatus("APPROVED");
            expense.setDecidedByName(name(user));
        }
        expenses.save(expense);
        audit.record("expense.add", "ExpenseClaim", expense.getId(), expense.getKind() + " " + expense.getAmount() + " €");
        return view(expense, names(user), new HashMap<>());
    }

    @Transactional
    public ExpenseView decideExpense(User user, long id, boolean approve) {
        requireOffice(user);
        WorkforceRows.Expense expense = expenses.findById(id).filter((e) -> e.getTenantId().equals(tenantOf(user))).orElseThrow(() -> notFound("Korvausta ei löydy."));
        expense.setStatus(approve ? "APPROVED" : "REJECTED");
        expense.setDecidedByName(name(user));
        audit.record(approve ? "expense.approve" : "expense.reject", "ExpenseClaim", id, expense.getAmount() + " €");
        return view(expenses.save(expense), names(user), new HashMap<>());
    }

    @Transactional
    public void deleteExpense(User user, long id) {
        requireWriter(user);
        WorkforceRows.Expense expense = expenses.findById(id).filter((e) -> e.getTenantId().equals(tenantOf(user))).orElseThrow(() -> notFound("Korvausta ei löydy."));
        if (!user.getRole().actsForOthers() && (!expense.getUserId().equals(user.getId()) || !"PENDING".equals(expense.getStatus()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Voit poistaa vain oman, hyväksymättömän korvauksen.");
        }
        expenses.delete(expense);
        audit.record("expense.delete", "ExpenseClaim", id, expense.getAmount() + " €");
    }

    // ---- hour balance ----

    /**
     * Logged hours against the target: weekdays in the period times the person's daily hours, minus
     * weekdays covered by approved absences. Rejected hours do not count.
     */
    @Transactional(readOnly = true)
    public Balance balance(User user, Long userId, LocalDate from, LocalDate to) {
        Long who = userId == null ? user.getId() : scope(user, userId);
        if (from == null || to == null || to.isBefore(from) || from.plusDays(400).isBefore(to)) throw bad("Valitse jakso, enintään vuosi.");
        Long tenantId = tenantOf(user);
        BigDecimal daily = pay.findByUserIdAndTenantId(who, tenantId).map(WorkforceRows.Pay::getDailyHours).orElse(new BigDecimal("7.50"));
        List<WorkforceRows.Absence> away = absences.findByTenantId(tenantId).stream()
            .filter((a) -> a.getUserId().equals(who) && "APPROVED".equals(a.getStatus())).toList();
        int workdays = 0;
        int absent = 0;
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
            workdays++;
            LocalDate d = day;
            if (away.stream().anyMatch((a) -> !d.isBefore(a.getStartDate()) && !d.isAfter(a.getEndDate()))) absent++;
        }
        BigDecimal target = daily.multiply(BigDecimal.valueOf(workdays - absent));
        BigDecimal worked = hours.findByTenantAndDateRange(tenantId, from, to).stream()
            .filter((e) -> e.getUser() != null && e.getUser().getId().equals(who) && e.getStatus() != TimesheetStatus.REJECTED)
            .map(TimesheetEntry::getTotalHours).filter((h) -> h != null).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal claimed = expenses.findByTenantId(tenantId).stream()
            .filter((e) -> e.getUserId().equals(who) && !"REJECTED".equals(e.getStatus()) && !e.getClaimDate().isBefore(from) && !e.getClaimDate().isAfter(to))
            .map(WorkforceRows.Expense::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Balance(who, from, to, daily, workdays, absent, target.setScale(2, RoundingMode.HALF_UP), worked.setScale(2, RoundingMode.HALF_UP),
            worked.subtract(target).setScale(2, RoundingMode.HALF_UP), claimed.setScale(2, RoundingMode.HALF_UP));
    }

    // ---- pay details and rates ----

    @Transactional(readOnly = true)
    public List<PayView> pay(User user) {
        requireOffice(user);
        Long tenantId = tenantOf(user);
        Map<Long, WorkforceRows.Pay> rows = new HashMap<>();
        pay.findByTenantId(tenantId).forEach((p) -> rows.put(p.getUserId(), p));
        List<PayView> out = new ArrayList<>();
        for (User u : users.findByTenant(tenantId)) {
            WorkforceRows.Pay p = rows.get(u.getId());
            out.add(new PayView(u.getId(), name(u), u.getEmail(), u.getRole().name(), p == null ? null : p.getEmployeeNumber(), p == null ? null : p.getHourlyWage(),
                p == null ? null : p.getHourlyCost(), p == null ? new BigDecimal("7.50") : p.getDailyHours(), p == null ? null : p.getWageGroup(), p == null ? null : p.getTaxNumber()));
        }
        out.sort(Comparator.comparing(PayView::name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    @Transactional
    public PayView setPay(User user, long userId, PayInput input) {
        requireOffice(user);
        Long tenantId = tenantOf(user);
        User person = users.findByIdAndTenantId(userId, tenantId).orElseThrow(() -> notFound("Käyttäjää ei löydy."));
        BigDecimal daily = input.dailyHours() == null ? new BigDecimal("7.50") : input.dailyHours();
        if (daily.signum() < 0 || daily.compareTo(new BigDecimal("24")) > 0) throw bad("Päivittäinen työaika 0–24 h.");
        for (BigDecimal money : new BigDecimal[] {input.hourlyWage(), input.hourlyCost()}) {
            if (money != null && (money.signum() < 0 || money.compareTo(new BigDecimal("1000")) > 0)) throw bad("Tarkista tuntipalkka.");
        }
        WorkforceRows.Pay row = pay.findByUserIdAndTenantId(userId, tenantId).orElseGet(() -> {
            WorkforceRows.Pay created = new WorkforceRows.Pay();
            created.setTenantId(tenantId);
            created.setUserId(userId);
            return created;
        });
        row.setEmployeeNumber(clean(input.employeeNumber(), 40));
        row.setHourlyWage(input.hourlyWage());
        row.setHourlyCost(input.hourlyCost());
        row.setDailyHours(daily);
        row.setWageGroup(clean(input.wageGroup(), 60));
        String tax = input.taxNumber() == null ? null : input.taxNumber().replaceAll("\\s", "");
        if (tax != null && !tax.isEmpty() && !tax.matches("\\d{12}")) throw bad("Veronumerossa on 12 numeroa.");
        row.setTaxNumber(tax == null || tax.isEmpty() ? null : tax);
        row.setUpdatedAt(Instant.now());
        pay.save(row);
        audit.record("pay.update", "User", userId, name(person));
        return new PayView(userId, name(person), person.getEmail(), person.getRole().name(), row.getEmployeeNumber(), row.getHourlyWage(), row.getHourlyCost(), row.getDailyHours(), row.getWageGroup(), row.getTaxNumber());
    }

    @Transactional(readOnly = true)
    public RatesView rates(User user) {
        return rates.findFirstByTenantId(tenantOf(user)).map((r) -> new RatesView(r.getKmRate(), r.getDailyFull(), r.getDailyPartial(), r.getMeal()))
            .orElse(new RatesView(DEFAULT_KM, DEFAULT_DAILY_FULL, DEFAULT_DAILY_PARTIAL, DEFAULT_MEAL));
    }

    @Transactional
    public RatesView setRates(User user, RatesView input) {
        if (user.getRole() != Role.OWNER) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Korvaustaksat muuttaa yrityksen omistaja.");
        for (BigDecimal v : new BigDecimal[] {input.kmRate(), input.dailyFull(), input.dailyPartial(), input.meal()}) {
            if (v == null || v.signum() < 0 || v.compareTo(new BigDecimal("500")) > 0) throw bad("Tarkista korvaustaksat.");
        }
        WorkforceRows.Rates row = rates.findFirstByTenantId(tenantOf(user)).orElseGet(() -> {
            WorkforceRows.Rates created = new WorkforceRows.Rates();
            created.setTenantId(tenantOf(user));
            return created;
        });
        row.setKmRate(input.kmRate());
        row.setDailyFull(input.dailyFull());
        row.setDailyPartial(input.dailyPartial());
        row.setMeal(input.meal());
        row.setUpdatedAt(Instant.now());
        rates.save(row);
        audit.record("expense.rates", "Tenant", tenantOf(user), input.toString());
        return input;
    }

    /** Each person's hourly cost with overheads, where set; used for labour cost in job profitability. */
    @Transactional(readOnly = true)
    public Map<Long, BigDecimal> hourlyCosts(Long tenantId) {
        Map<Long, BigDecimal> out = new HashMap<>();
        pay.findByTenantId(tenantId).forEach((p) -> {
            if (p.getHourlyCost() != null) out.put(p.getUserId(), p.getHourlyCost());
        });
        return out;
    }

    /** Approved absences and expense claims in a period, for the payroll file. */
    @Transactional(readOnly = true)
    public List<WorkforceRows.Absence> approvedAbsences(Long tenantId, LocalDate from, LocalDate to) {
        return absences.findByTenantId(tenantId).stream().filter((a) -> "APPROVED".equals(a.getStatus()) && overlaps(a.getStartDate(), a.getEndDate(), from, to)).toList();
    }

    @Transactional(readOnly = true)
    public List<WorkforceRows.Expense> approvedExpenses(Long tenantId, LocalDate from, LocalDate to) {
        return expenses.findByTenantId(tenantId).stream()
            .filter((e) -> "APPROVED".equals(e.getStatus()) && !e.getClaimDate().isBefore(from) && !e.getClaimDate().isAfter(to)).toList();
    }

    @Transactional(readOnly = true)
    public Map<Long, WorkforceRows.Pay> payRows(Long tenantId) {
        Map<Long, WorkforceRows.Pay> out = new HashMap<>();
        pay.findByTenantId(tenantId).forEach((p) -> out.put(p.getUserId(), p));
        return out;
    }

    /** Weekdays of an absence inside a period. */
    public static int workdays(LocalDate start, LocalDate end, LocalDate from, LocalDate to) {
        LocalDate a = from == null || start.isAfter(from) ? start : from;
        LocalDate b = to == null || end.isBefore(to) ? end : to;
        int n = 0;
        for (LocalDate d = a; !d.isAfter(b); d = d.plusDays(1)) {
            if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) n++;
        }
        return n;
    }

    // ---- kinds (Asetukset > Poissaolo- ja kulukorvauslajit) ----

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.settings.CompanySettingsService companySettings;

    public com.erp.backend.settings.CompanySettings.Kinds kindsOf(Long tenantId) {
        return companySettings.get(tenantId).kinds();
    }

    /** The kinds people may choose now: code to the company's name, in the company's order. */
    public Map<String, String> choosable(List<com.erp.backend.settings.CompanySettings.Kind> kinds) {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        for (var k : kinds) if (k.enabled()) out.put(k.code(), k.label());
        return out;
    }

    /** The company's name for a kind; one switched off since still shows its name on old entries. */
    public static String labelOf(List<com.erp.backend.settings.CompanySettings.Kind> kinds, String code, Map<String, String> builtIn) {
        return kinds.stream().filter((k) -> k.code().equals(code)).map(com.erp.backend.settings.CompanySettings.Kind::label).findFirst()
            .orElse(builtIn.getOrDefault(code, code));
    }

    /** The payroll system's code (palkkalaji) for a kind, or the kind itself when none is set. */
    public static String payrollCodeOf(List<com.erp.backend.settings.CompanySettings.Kind> kinds, String code) {
        return kinds.stream().filter((k) -> k.code().equals(code) && k.payrollCode() != null).map(com.erp.backend.settings.CompanySettings.Kind::payrollCode)
            .findFirst().orElse(code);
    }

    private static boolean enabled(List<com.erp.backend.settings.CompanySettings.Kind> kinds, String code) {
        return code != null && kinds.stream().anyMatch((k) -> k.code().equals(code) && k.enabled());
    }

    // ---- helpers ----

    private AbsenceView view(WorkforceRows.Absence a, Map<Long, String> names) {
        int days = workdays(a.getStartDate(), a.getEndDate(), null, null);
        BigDecimal perDay = a.getHoursPerDay() != null ? a.getHoursPerDay()
            : pay.findByUserIdAndTenantId(a.getUserId(), a.getTenantId()).map(WorkforceRows.Pay::getDailyHours).orElse(new BigDecimal("7.50"));
        return new AbsenceView(a.getId(), a.getUserId(), names.get(a.getUserId()), a.getKind(), labelOf(kindsOf(a.getTenantId()).absences(), a.getKind(), ABSENCE_KINDS), a.getStartDate(), a.getEndDate(),
            days, perDay.multiply(BigDecimal.valueOf(days)).setScale(2, RoundingMode.HALF_UP), a.getNote(), a.getStatus(), a.getCreatedByName(), a.getDecidedByName());
    }

    private ExpenseView view(WorkforceRows.Expense e, Map<Long, String> names, Map<Long, String> jobs) {
        String job = e.getProjectId() == null ? null : jobs.computeIfAbsent(e.getProjectId(),
            (id) -> projects.findById(id).map((p) -> p.getCode() + " " + p.getName()).orElse(null));
        return new ExpenseView(e.getId(), e.getUserId(), names.get(e.getUserId()), e.getProjectId(), job, e.getClaimDate(), e.getKind(), labelOf(kindsOf(e.getTenantId()).expenses(), e.getKind(), EXPENSE_KINDS),
            e.getQuantity(), e.getUnitPrice(), e.getAmount(), e.getDescription(), e.getRoute(), e.getStatus(), e.getCreatedByName(), e.getDecidedByName());
    }

    private Map<Long, String> names(User user) {
        Map<Long, String> out = new HashMap<>();
        users.findByTenant(tenantOf(user)).forEach((u) -> out.put(u.getId(), name(u)));
        return out;
    }

    /** Whose rows a list shows: field workers only their own; the office anyone (null = everyone). */
    private static Long scope(User user, Long userId) {
        if (!user.getRole().seesOfficeData()) return user.getId();
        return userId;
    }

    /** Whose row a new entry is for: field workers only themselves. */
    private Long target(User user, Long userId) {
        if (userId == null || userId.equals(user.getId())) return user.getId();
        if (!user.getRole().actsForOthers()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Voit kirjata vain omia poissaoloja ja korvauksia.");
        users.findByIdAndTenantId(userId, tenantOf(user)).orElseThrow(() -> notFound("Käyttäjää ei löydy."));
        return userId;
    }

    private static boolean overlaps(LocalDate start, LocalDate end, LocalDate from, LocalDate to) {
        return (to == null || !start.isAfter(to)) && (from == null || !end.isBefore(from));
    }

    private static Long tenantOf(User user) {
        return user.getTenant().getId();
    }

    private static String name(User user) {
        return (user.getFirstName() + " " + user.getLastName()).strip();
    }

    private static String clean(String value, int max) {
        if (value == null || value.isBlank()) return null;
        String v = value.strip();
        return v.length() > max ? v.substring(0, max) : v;
    }

    private static BigDecimal positive(BigDecimal value, String message) {
        if (value == null || value.signum() <= 0) throw bad(message);
        return value;
    }

    private static void requireWriter(User user) {
        if (user.getRole() == Role.READ_ONLY) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Lukuoikeudella ei voi tehdä muutoksia.");
    }

    private static void requireOffice(User user) {
        if (!user.getRole().actsForOthers()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tämä kuuluu toimistolle.");
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    private static Map<String, String> labels(String... pairs) {
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) out.put(pairs[i], pairs[i + 1]);
        return java.util.Collections.unmodifiableMap(out);
    }

    static final Set<String> STATUSES = Set.of("PENDING", "APPROVED", "REJECTED");
}
