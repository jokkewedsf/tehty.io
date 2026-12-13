package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.erp.backend.tenancy.CompanySlugs;

class CompanySlugsTest {

    @Test
    void finnishNamesBecomeAsciiAddresses() {
        assertThat(CompanySlugs.fromName("Putki & Lämpö Oy")).isEqualTo("putki-lampo");
        assertThat(CompanySlugs.fromName("Sähkö-Åkerman Ab")).isEqualTo("sahko-akerman");
        assertThat(CompanySlugs.fromName("Kiinteistöhuolto Mäki Ky")).isEqualTo("kiinteistohuolto-maki");
        assertThat(CompanySlugs.fromName("  LVI-Työt   Tmi ")).isEqualTo("lvi-tyot");
        assertThat(CompanySlugs.fromName("Oy Rakennus AB")).isEqualTo("rakennus");
    }

    @Test
    void reservedOrTooShortNamesGetASuffix() {
        assertThat(CompanySlugs.fromName("Admin Oy")).isEqualTo("admin-yritys");
        assertThat(CompanySlugs.fromName("AB Oy")).isEqualTo("yritys");
        assertThat(CompanySlugs.fromName("Ö Oy")).isEqualTo("o-yritys");
    }

    @Test
    void longNamesAreCutAtFortyCharacters() {
        String slug = CompanySlugs.fromName("Erittäin pitkän nimen rakennus- ja saneerausliike Oy");
        assertThat(slug.length()).isLessThanOrEqualTo(40);
        assertThat(slug).doesNotEndWith("-");
    }

    @Test
    void chosenAddressesAreChecked() {
        assertThat(CompanySlugs.problem("putki-lampo")).isNull();
        assertThat(CompanySlugs.problem("www")).isEqualTo("Osoite on varattu");
        assertThat(CompanySlugs.problem("api")).isEqualTo("Osoite on varattu");
        assertThat(CompanySlugs.problem("ab")).contains("vähintään 3");
        assertThat(CompanySlugs.problem("-alku")).contains("pieniä kirjaimia");
        assertThat(CompanySlugs.problem("Iso")).contains("pieniä kirjaimia");
        assertThat(CompanySlugs.problem("kaksi--viivaa")).contains("kahta väliviivaa");
        assertThat(CompanySlugs.normalize(" Mäki ")).isEqualTo("maki");
    }
}
