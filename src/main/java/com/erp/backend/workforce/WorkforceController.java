package com.erp.backend.workforce;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.entities.User;

@RestController
@RequestMapping("/api/workforce")
public class WorkforceController {

    public record Decision(boolean approve) {
    }

    private final Workforce workforce;

    public WorkforceController(Workforce workforce) {
        this.workforce = workforce;
    }

    @GetMapping("/kinds")
    public Map<String, Object> kinds(@AuthenticationPrincipal User user) {
        var kinds = workforce.kindsOf(user.getTenant().getId());
        return Map.of("absences", workforce.choosable(kinds.absences()), "expenses", workforce.choosable(kinds.expenses()), "rates", workforce.rates(user));
    }

    @GetMapping("/absences")
    public List<Workforce.AbsenceView> absences(@AuthenticationPrincipal User user, @RequestParam(required = false) Long userId,
                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return workforce.absences(user, userId, from, to);
    }

    @PostMapping("/absences")
    public Workforce.AbsenceView addAbsence(@AuthenticationPrincipal User user, @RequestBody Workforce.AbsenceInput input) {
        return workforce.addAbsence(user, input);
    }

    @PostMapping("/absences/{id}/decision")
    public Workforce.AbsenceView decideAbsence(@AuthenticationPrincipal User user, @PathVariable long id, @RequestBody Decision decision) {
        return workforce.decideAbsence(user, id, decision.approve());
    }

    @DeleteMapping("/absences/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAbsence(@AuthenticationPrincipal User user, @PathVariable long id) {
        workforce.deleteAbsence(user, id);
    }

    @GetMapping("/expenses")
    public List<Workforce.ExpenseView> expenses(@AuthenticationPrincipal User user, @RequestParam(required = false) Long userId,
                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return workforce.expenses(user, userId, from, to);
    }

    @PostMapping("/expenses")
    public Workforce.ExpenseView addExpense(@AuthenticationPrincipal User user, @RequestBody Workforce.ExpenseInput input) {
        return workforce.addExpense(user, input);
    }

    @PostMapping("/expenses/{id}/decision")
    public Workforce.ExpenseView decideExpense(@AuthenticationPrincipal User user, @PathVariable long id, @RequestBody Decision decision) {
        return workforce.decideExpense(user, id, decision.approve());
    }

    @DeleteMapping("/expenses/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteExpense(@AuthenticationPrincipal User user, @PathVariable long id) {
        workforce.deleteExpense(user, id);
    }

    @GetMapping("/balance")
    public Workforce.Balance balance(@AuthenticationPrincipal User user, @RequestParam(required = false) Long userId,
                                     @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                     @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return workforce.balance(user, userId, from, to);
    }

    @GetMapping("/supplements")
    public List<Workforce.SupplementView> supplements(@AuthenticationPrincipal User user,
                                                      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return workforce.supplements(user, from, to);
    }

    @GetMapping("/holidays")
    public List<Workforce.HolidayView> holidays(@AuthenticationPrincipal User user,
                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return workforce.holidays(user, asOf);
    }

    @GetMapping("/pay")
    public List<Workforce.PayView> pay(@AuthenticationPrincipal User user) {
        return workforce.pay(user);
    }

    @PutMapping("/pay/{userId}")
    public Workforce.PayView setPay(@AuthenticationPrincipal User user, @PathVariable long userId, @RequestBody Workforce.PayInput input) {
        return workforce.setPay(user, userId, input);
    }

    @PutMapping("/rates")
    public Workforce.RatesView setRates(@AuthenticationPrincipal User user, @RequestBody Workforce.RatesView input) {
        return workforce.setRates(user, input);
    }
}
