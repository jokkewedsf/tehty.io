package com.erp.backend.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/** Finnish number, VAT, business ID, phone and address formats, and reading CSV and Excel files. */
class ImportFormatsTest {

    @Test
    void readsFinnishNumbersAndVat() {
        assertThat(ImportFormats.decimal("1 234,50 €")).isEqualByComparingTo("1234.50");
        assertThat(ImportFormats.decimal("1.234,50")).isEqualByComparingTo("1234.50");
        assertThat(ImportFormats.decimal("1,234.50")).isEqualByComparingTo("1234.50");
        assertThat(ImportFormats.decimal("12,5")).isEqualByComparingTo("12.5");
        assertThat(ImportFormats.decimal(" ")).isNull();
        assertThatThrownBy(() -> ImportFormats.decimal("kymmenen")).hasMessageContaining("ei ole luku");
        assertThat(ImportFormats.vat("25,5 %")).isEqualByComparingTo("25.5");
        assertThat(ImportFormats.vat("0,255")).isEqualByComparingTo("25.5");
        assertThat(ImportFormats.vat("14")).isEqualByComparingTo("14");
        assertThatThrownBy(() -> ImportFormats.vat("255")).hasMessageContaining("0–100");
    }

    @Test
    void readsBusinessIdsPhonesEmailsAndAddresses() {
        assertThat(ImportFormats.businessId("01120389")).isEqualTo("0112038-9");
        assertThat(ImportFormats.businessId("112038-9")).isEqualTo("0112038-9");
        assertThatThrownBy(() -> ImportFormats.businessId("1234567-8")).hasMessageContaining("ei ole kelvollinen");
        assertThat(ImportFormats.phone("040 123 4567")).isEqualTo("+358 40 1234567");
        assertThat(ImportFormats.phone("+358 9 123 456")).isEqualTo("+358 9 123456");
        assertThat(ImportFormats.phone("00358501234567")).isEqualTo("+358 50 1234567");
        assertThatThrownBy(() -> ImportFormats.phone("12")).hasMessageContaining("ei kelpaa");
        assertThat(ImportFormats.email(" Matti@Example.FI ")).isEqualTo("matti@example.fi");
        assertThatThrownBy(() -> ImportFormats.email("matti(at)example")).hasMessageContaining("ei kelpaa");
        assertThat(ImportFormats.splitAddress("Hämeenkatu 1, 33100 Tampere")).containsExactly("Hämeenkatu 1", "33100", "Tampere");
        assertThat(ImportFormats.splitAddress("Hämeenkatu 1")).isNull();
        assertThatThrownBy(() -> ImportFormats.postalCode("3310")).hasMessageContaining("viisinumeroinen");
    }

    @Test
    void readsExcelSavedCsvAndXlsx() throws Exception {
        byte[] ansi = "Nimi;Y-tunnus;Paikkakunta\r\nPutkiliike Mäkelä Oy;0112038-9;Hämeenlinna\r\n;;\r\n".getBytes(Charset.forName("windows-1252"));
        ImportFile csv = ImportFile.read("asiakkaat.csv", ansi);
        assertThat(csv.headers()).containsExactly("Nimi", "Y-tunnus", "Paikkakunta");
        assertThat(csv.rows()).hasSize(1);
        assertThat(csv.rows().get(0).get(0)).isEqualTo("Putkiliike Mäkelä Oy");

        byte[] comma = "﻿code,name,price\nA-1,\"Venttiili, DN20\",\"12,40\"\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        ImportFile english = ImportFile.read("prices.csv", comma);
        assertThat(english.headers()).containsExactly("code", "name", "price");
        assertThat(english.rows().get(0)).containsExactly("A-1", "Venttiili, DN20", "12,40");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet("Hinnasto");
            var header = sheet.createRow(0);
            header.createCell(0).setCellValue("Tuotekoodi");
            header.createCell(1).setCellValue("Hinta");
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue("LVI-1");
            row.createCell(1).setCellValue(18.9);
            workbook.write(out);
        }
        ImportFile xlsx = ImportFile.read("hinnasto.xlsx", out.toByteArray());
        assertThat(xlsx.headers()).containsExactly("Tuotekoodi", "Hinta");
        assertThat(ImportFormats.decimal(xlsx.rows().get(0).get(1))).isEqualByComparingTo("18.9");

        assertThatThrownBy(() -> ImportFile.read("tyhja.csv", "Nimi\n".getBytes())).hasMessageContaining("ei ole rivejä");
    }

    @Test
    void guessesColumnsFromFinnishSwedishAndEnglishHeaders() {
        assertThat(ImportKind.CUSTOMERS.guess("Y-tunnus").key()).isEqualTo("businessId");
        assertThat(ImportKind.CUSTOMERS.guess("Sähköposti").key()).isEqualTo("email");
        assertThat(ImportKind.CUSTOMERS.guess("Postinro").key()).isEqualTo("postalCode");
        assertThat(ImportKind.MATERIALS.guess("LVI-numero").key()).isEqualTo("sku");
        assertThat(ImportKind.MATERIALS.guess("Ovh").key()).isEqualTo("salesPrice");
        assertThat(ImportKind.MATERIALS.guess("Nettohinta").key()).isEqualTo("purchasePrice");
        assertThat(ImportKind.MATERIALS.guess("Moms").key()).isEqualTo("vat");
        assertThat(ImportKind.MATERIALS.guess("Varastosaldo")).isNull();
    }
}
