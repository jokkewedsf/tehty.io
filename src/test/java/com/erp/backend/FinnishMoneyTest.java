package com.erp.backend;

import com.erp.backend.services.FinnishMoney;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class FinnishMoneyTest {

    @Test
    void referenceNumberUses731WeightsFromTheRight() {
        assertThat(FinnishMoney.referenceNumber("123456")).isEqualTo("1234561");
        assertThat(FinnishMoney.referenceNumber("L-1048")).isEqualTo("10485");
    }

    @Test
    void householdCreditSubtractsTheAnnualDeductible() {
        assertThat(FinnishMoney.householdCredit(new BigDecimal("1000"))).isEqualByComparingTo("352.00");
        assertThat(FinnishMoney.householdCredit(new BigDecimal("100"))).isEqualByComparingTo("0.00");
    }
}
