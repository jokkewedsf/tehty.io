package com.erp.backend.imports;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * An uploaded CSV or Excel file as a header row and data rows of text. CSV: UTF-8 (with or without
 * BOM) or Windows-1252 as Finnish Excel saves it; separator ; , or tab, whichever the header uses
 * most. Excel: the first sheet, cells as they are shown. Empty rows are dropped.
 */
public record ImportFile(String fileName, List<String> headers, List<List<String>> rows) {

    public static final int MAX_ROWS = 5000;

    public static ImportFile read(String fileName, byte[] data) {
        String name = fileName == null ? "tiedosto" : fileName;
        if (data.length == 0) throw new ImportFormats.Invalid("Tiedosto on tyhjä.");
        boolean excel = name.toLowerCase().endsWith(".xlsx") || name.toLowerCase().endsWith(".xls")
            || (data.length > 4 && data[0] == 'P' && data[1] == 'K');
        ImportFile file = excel ? excel(name, data) : csv(name, data);
        if (file.headers().stream().allMatch(String::isBlank)) throw new ImportFormats.Invalid("Tiedoston ensimmäisellä rivillä pitää olla sarakkeiden otsikot.");
        if (file.rows().isEmpty()) throw new ImportFormats.Invalid("Tiedostossa ei ole rivejä otsikon jälkeen.");
        if (file.rows().size() > MAX_ROWS) throw new ImportFormats.Invalid("Tiedostossa on yli " + MAX_ROWS + " riviä. Jaa se osiin.");
        return file;
    }

    private static ImportFile csv(String name, byte[] data) {
        String text = decode(data);
        if (text.startsWith("﻿")) text = text.substring(1);
        String firstLine = text.lines().findFirst().orElse("");
        char delimiter = ';';
        long best = -1;
        for (char candidate : new char[] {';', ',', '\t'}) {
            long count = firstLine.chars().filter((c) -> c == candidate).count();
            if (count > best) { best = count; delimiter = candidate; }
        }
        CSVFormat format = CSVFormat.DEFAULT.builder().setDelimiter(delimiter).setIgnoreEmptyLines(true).setTrim(true).build();
        List<String> headers = null;
        List<List<String>> rows = new ArrayList<>();
        try (CSVParser parser = CSVParser.parse(new StringReader(text), format)) {
            for (CSVRecord record : parser) {
                List<String> values = new ArrayList<>();
                record.forEach(values::add);
                if (headers == null) { headers = values; continue; }
                if (values.stream().allMatch(String::isBlank)) continue;
                rows.add(values);
                if (rows.size() > MAX_ROWS) break;
            }
        } catch (IOException | RuntimeException e) {
            throw new ImportFormats.Invalid("CSV-tiedostoa ei voitu lukea: tarkista, että se on tallennettu CSV-muodossa.");
        }
        return new ImportFile(name, headers == null ? List.of() : headers, rows);
    }

    private static String decode(byte[] data) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString();
        } catch (CharacterCodingException e) {
            return new String(data, Charset.forName("windows-1252"));
        }
    }

    private static ImportFile excel(String name, byte[] data) {
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(data))) {
            Sheet sheet = workbook.getSheetAt(0);
            DataFormatter formatter = new DataFormatter(java.util.Locale.forLanguageTag("fi-FI"));
            List<String> headers = null;
            List<List<String>> rows = new ArrayList<>();
            int width = 0;
            for (Row row : sheet) {
                List<String> values = new ArrayList<>();
                int last = Math.max(row.getLastCellNum(), headers == null ? 0 : width);
                for (int i = 0; i < last; i++) {
                    Cell cell = row.getCell(i);
                    values.add(cell == null ? "" : formatter.formatCellValue(cell).strip());
                }
                if (headers == null) {
                    if (values.stream().allMatch(String::isBlank)) continue;
                    headers = values;
                    width = values.size();
                    continue;
                }
                if (values.stream().allMatch(String::isBlank)) continue;
                rows.add(values);
                if (rows.size() > MAX_ROWS) break;
            }
            return new ImportFile(name, headers == null ? List.of() : headers, rows);
        } catch (IOException | RuntimeException e) {
            throw new ImportFormats.Invalid("Excel-tiedostoa ei voitu lukea. Tallenna se .xlsx- tai CSV-muodossa.");
        }
    }

    public String value(List<String> row, Integer column) {
        return column == null || column < 0 || column >= row.size() ? null : row.get(column);
    }
}
