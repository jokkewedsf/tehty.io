package com.erp.backend.payments;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.erp.backend.entities.User;

@RestController
public class BankPaymentController {

    private final BankPayments payments;

    public BankPaymentController(BankPayments payments) {
        this.payments = payments;
    }

    /** Preview (save=false) or import (save=true) a bank statement or reference payment file. */
    @PostMapping("/api/invoices/payments/import")
    public BankPayments.Result importFile(@AuthenticationPrincipal User user, @RequestPart("file") MultipartFile file,
                                          @RequestParam(defaultValue = "false") boolean save) throws IOException {
        if (file.getSize() > 10_000_000) throw new IllegalArgumentException("Tiedosto on liian suuri (enintään 10 Mt).");
        return payments.run(user, file.getBytes(), file.getOriginalFilename(), save);
    }

    @GetMapping("/api/invoices/payments/unmatched")
    public List<Map<String, Object>> unmatched(@AuthenticationPrincipal User user) {
        return payments.unmatched(user);
    }
}
