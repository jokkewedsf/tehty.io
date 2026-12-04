package com.erp.backend.services;

import com.erp.backend.entities.Product;
import com.erp.backend.entities.Talo80Category;
import com.erp.backend.entities.Tenant;
import com.erp.backend.repositories.ProductRepository;
import com.erp.backend.repositories.Talo80CategoryRepository;
import com.erp.backend.repositories.TenantRepository;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Service
public class PriceImportService {

    private final ProductRepository productRepository;
    private final TenantRepository tenantRepository;
    private final Talo80CategoryRepository talo80CategoryRepository;

    public PriceImportService(ProductRepository productRepository,
                             TenantRepository tenantRepository,
                             Talo80CategoryRepository talo80CategoryRepository) {
        this.productRepository = productRepository;
        this.tenantRepository = tenantRepository;
        this.talo80CategoryRepository = talo80CategoryRepository;
    }

    @Transactional
    public ImportSummary importWholesalerCsv(String csvBody, Long tenantId) {
        Tenant tenant = tenantRepository.findById(tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Tenant not found: " + tenantId));

        ImportSummary summary = new ImportSummary();
        try (CSVParser parser = CSVFormat.DEFAULT.builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .build()
                .parse(new StringReader(csvBody))) {

            for (CSVRecord record : parser) {
                String code = record.get("code");
                String name = record.get("name");
                String categoryCode = safeGet(record, "category_code", safeGet(record, "category", "GENERAL"));
                String categoryName = safeGet(record, "category", "General");

                Talo80Category category = ensureCategory(tenant, categoryCode, categoryName, null);
                Product product = productRepository.findByTenantIdAndCode(tenantId, code)
                    .orElse(new Product());
                product.setTenant(tenant);
                product.setCode(code);
                product.setName(name);
                product.setCategory(category);
                product.setTalo80Category(category.getCode());
                product.setUnitCost(parseDecimal(record.get("unit_cost")));
                product.setUnitPrice(parseDecimal(record.get("unit_price")));
                product.setWholesalerName(safeGet(record, "wholesaler", "UNKNOWN"));
                productRepository.save(product);
                summary.increment();
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to parse price CSV", e);
        }

        return summary;
    }

    @Transactional
    public ImportSummary importWholesalerXlsx(byte[] xlsxBytes, Long tenantId) {
        Tenant tenant = tenantRepository.findById(tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Tenant not found: " + tenantId));

        ImportSummary summary = new ImportSummary();
        try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(xlsxBytes))) {
            Sheet sheet = workbook.getSheetAt(0);
            for (int rowIndex = 1; rowIndex <= sheet.getLastRowNum(); rowIndex++) {
                Row row = sheet.getRow(rowIndex);
                if (row == null) {
                    continue;
                }

                String code = getCellString(row, 0);
                String name = getCellString(row, 1);
                String categoryCode = getCellString(row, 2);
                String categoryName = getCellString(row, 3);
                BigDecimal unitCost = parseDecimal(getCellString(row, 4));
                BigDecimal unitPrice = parseDecimal(getCellString(row, 5));

                if (code == null || code.isBlank()) {
                    continue;
                }

                Talo80Category category = ensureCategory(tenant, categoryCode, categoryName, null);
                Product product = productRepository.findByTenantIdAndCode(tenantId, code)
                    .orElse(new Product());
                product.setTenant(tenant);
                product.setCode(code);
                product.setName(name);
                product.setCategory(category);
                product.setTalo80Category(category.getCode());
                product.setUnitCost(unitCost);
                product.setUnitPrice(unitPrice);
                product.setWholesalerName("EXCEL_IMPORT");
                productRepository.save(product);
                summary.increment();
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to parse price XLSX", e);
        }

        return summary;
    }

    @Transactional
    public ImportSummary importTalo80Csv(String csvBody, Long tenantId) {
        Tenant tenant = tenantRepository.findById(tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Tenant not found: " + tenantId));

        ImportSummary summary = new ImportSummary();
        Map<String, Talo80Category> categoryCache = new HashMap<>();

        try (CSVParser parser = CSVFormat.DEFAULT.builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .build()
                .parse(new StringReader(csvBody))) {

            for (CSVRecord record : parser) {
                String code = record.get("code");
                String title = record.get("title");
                String parentCode = safeGet(record, "parent_code", "").trim();
                String description = safeGet(record, "description", "");

                final Talo80Category[] parentRef = {null};
                if (!parentCode.isBlank()) {
                    parentRef[0] = categoryCache.computeIfAbsent(parentCode, key -> talo80CategoryRepository
                        .findByTenantIdAndCode(tenantId, key)
                        .orElseGet(() -> ensureCategory(tenant, key, key, null)));
                }

                Talo80Category category = talo80CategoryRepository.findByTenantIdAndCode(tenantId, code)
                    .orElseGet(() -> {
                        Talo80Category newCategory = new Talo80Category();
                        newCategory.setTenant(tenant);
                        newCategory.setCode(code);
                        newCategory.setTitle(title);
                        newCategory.setDescription(description);
                        newCategory.setParent(parentRef[0]);
                        return talo80CategoryRepository.save(newCategory);
                    });

                category.setTitle(title);
                category.setDescription(description);
                category.setParent(parentRef[0]);
                categoryCache.put(code, talo80CategoryRepository.save(category));
                summary.increment();
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to parse Talo80 CSV", e);
        }

        return summary;
    }

    private Talo80Category ensureCategory(Tenant tenant, String categoryCode, String categoryName, Talo80Category parent) {
        String normalized = categoryCode == null || categoryCode.isBlank() ? "GENERAL" : categoryCode.trim();
        Optional<Talo80Category> existing = talo80CategoryRepository.findByTenantIdAndCode(tenant.getId(), normalized);
        if (existing.isPresent()) {
            Talo80Category category = existing.get();
            category.setTitle(categoryName == null || categoryName.isBlank() ? category.getTitle() : categoryName);
            return talo80CategoryRepository.save(category);
        }

        Talo80Category category = new Talo80Category();
        category.setTenant(tenant);
        category.setCode(normalized);
        category.setTitle(categoryName == null || categoryName.isBlank() ? normalized : categoryName);
        category.setParent(parent);
        return talo80CategoryRepository.save(category);
    }

    private String safeGet(CSVRecord record, String key, String defaultValue) {
        if (record == null || !record.isMapped(key)) {
            return defaultValue;
        }
        String value = record.get(key);
        return value == null ? defaultValue : value;
    }

    private BigDecimal parseDecimal(String value) {
        if (value == null || value.isBlank()) {
            return BigDecimal.ZERO;
        }

        String cleaned = value.trim().replace("€", "").replace(" ", "");
        if (cleaned.matches("^-?\\d+(?:\\.\\d{1,2})$")) {
            return new BigDecimal(cleaned);
        }
        if (cleaned.matches("^-?\\d+(?:,\\d{1,2})$")) {
            return new BigDecimal(cleaned.replace(',', '.'));
        }
        if (cleaned.matches("^-?\\d{1,3}(?:\\.\\d{3})*(?:,\\d{1,2})$")) {
            return new BigDecimal(cleaned.replace(".", "").replace(',', '.'));
        }
        if (cleaned.matches("^-?\\d{1,3}(?:,\\d{3})*(?:\\.\\d{1,2})$")) {
            return new BigDecimal(cleaned.replace(".", "").replace(',', '.'));
        }
        return new BigDecimal(cleaned.replace(".", "").replace(",", "."));
    }

    private String getCellString(Row row, int cellIndex) {
        if (row.getCell(cellIndex) == null) {
            return "";
        }
        return switch (row.getCell(cellIndex).getCellType()) {
            case STRING -> row.getCell(cellIndex).getStringCellValue();
            case NUMERIC -> String.valueOf(row.getCell(cellIndex).getNumericCellValue());
            case BOOLEAN -> String.valueOf(row.getCell(cellIndex).getBooleanCellValue());
            default -> row.getCell(cellIndex).toString();
        };
    }

    public static class ImportSummary {
        private int importedRows;

        public void increment() {
            importedRows++;
        }

        public int getImportedRows() {
            return importedRows;
        }
    }
}
