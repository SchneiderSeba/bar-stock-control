package com.barstock;

import com.barstock.model.Product;
import com.barstock.model.ProductSupplierSku;
import com.barstock.model.Supplier;
import com.barstock.model.SupplierInvoice;
import com.barstock.model.SupplierInvoiceItem;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser
@Transactional
class InventoryReadIntegrationTests {
    private static final ThreadLocal<List<String>> SQL = new ThreadLocal<>();
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EntityManager em;

    @TestConfiguration
    static class SqlTrace {
        @Bean HibernatePropertiesCustomizer statements() {
            return properties -> properties.put("hibernate.session_factory.statement_inspector",
                (StatementInspector) sql -> {
                    var current = SQL.get();
                    if (current != null) current.add(sql.toLowerCase(Locale.ROOT));
                    return sql;
                });
        }
    }

    @Test
    void catalogPagesStableRowsAndSearchesSupplierCodesWithoutHydratingProductEntities() throws Exception {
        Supplier supplier = supplier("Catalog Supplier");
        var ids = new ArrayList<Long>();
        for (int i = 0; i < 28; i++) {
            Product product = product("PAGE-" + i, "Catalog paging test", supplier);
            if (i == 0) {
                product.setImageData(new byte[16 * 1024]);
                product.setImageVersion("photo");
                ProductSupplierSku code = new ProductSupplierSku();
                code.setSupplier(supplier);
                code.setSku("INVOICE-ALT-0000");
                product.replaceSupplierSkus(List.of(code));
            }
            em.persist(product);
            ids.add(product.getId());
        }
        em.flush();
        em.clear();

        Read first = read("/api/products/page?q=catalog%20paging%20test");
        assertThat(first.body().path("items").size()).isEqualTo(25);
        assertThat(first.body().path("hasNext").asBoolean()).isTrue();
        assertThat(first.body().at("/items/0/id").asLong()).isEqualTo(ids.get(0));
        assertThat(first.body().at("/items/0/imageVersion").asText()).isEqualTo("photo");
        assertThat(first.body().at("/items/0/supplierSkus").isMissingNode()).isTrue();
        assertThat(first.sql()).hasSize(1);
        assertThat(first.sql().get(0)).doesNotContain("image_data", "image_content_type");

        Read last = read("/api/products/page?page=1&q=Catalog%20Paging%20Test");
        assertThat(last.body().at("/items/0/id").asLong()).isEqualTo(ids.get(25));
        assertThat(last.body().path("items").size()).isEqualTo(3);
        assertThat(last.body().path("hasNext").asBoolean()).isFalse();
        assertThat(read("/api/products/page?q=invoice-alt-0000").body().at("/items/0/id").asLong())
            .isEqualTo(ids.get(0));
        assertThat(read("/api/products/page?q=catalog%20supplier").body().path("items").size()).isEqualTo(25);

        assertThat(read("/api/products/" + ids.get(0)).body().at("/supplierSkus/0/sku").asText())
            .isEqualTo("INVOICE-ALT-0000");
        var options = read("/api/suppliers/" + supplier.getId() + "/invoice-products");
        assertThat(options.body().size()).isEqualTo(28);
        assertThat(options.body().at("/0/supplierSku").asText()).isEqualTo("INVOICE-ALT-0000");
        assertThat(options.body().at("/1/supplierSku").asText()).isEqualTo("PAGE-1");
        assertThat(options.sql()).hasSize(2).noneMatch(sql -> sql.contains("image_data"));
        assertThat(read("/api/products/page?page=-1").status()).isEqualTo(HttpStatus.BAD_REQUEST.value());
    }

    @Test
    void bulkProductSkuLookupSelectsOnlyCandidateCodesFromLargePhotographedCatalog() throws Exception {
        Supplier supplier = supplier("Bulk catalog lookup supplier");
        long supplierId = supplier.getId();
        for (int i = 0; i < 300; i++) {
            Product product = product("BULK-PHOTO-" + i, "Catalog fixture", supplier);
            product.setImageData(new byte[16 * 1024]);
            product.setImageContentType("image/png");
            product.setImageVersion("photo");
            ProductSupplierSku code = new ProductSupplierSku();
            code.setSupplier(supplier);
            code.setSku("PHOTO-SUP-" + i);
            product.replaceSupplierSkus(List.of(code));
            em.persist(product);
        }
        em.flush();
        em.clear();

        // Existing exact case, including request whitespace, must be rejected.
        var conflict = bulk(supplierId, item("BULK-NEW-1", "NEW-SUP-1"), item(" BULK-PHOTO-299 ", "NEW-SUP-2"));
        assertThat(conflict.status()).isEqualTo(409);
        assertCandidateOnlyLookup(conflict, 2);
        assertThat(em.createQuery("select count(p) from Product p where p.sku = :sku", Long.class)
                .setParameter("sku", "BULK-NEW-1").getSingleResult()).isZero();
    }

    @Test
    void bulkProductSkuLookupPreservesCaseAndLeadingZeros() throws Exception {
        Supplier supplier = supplier("Bulk case supplier");
        long supplierId = supplier.getId();
        em.persist(product("BULK-Case-001", "Stored mixed case", supplier));
        em.flush();
        em.clear();

        var created = bulk(supplierId, item(" bulk-Case-001 ", " 00019 "), item("bulk-Case-1", "19"));
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.body().at("/0/sku").asText()).isEqualTo("bulk-Case-001");
        assertThat(created.body().at("/0/supplierSkus/0/sku").asText()).isEqualTo("00019");
        assertThat(created.body().at("/1/sku").asText()).isEqualTo("bulk-Case-1");
        assertThat(created.body().at("/1/supplierSkus/0/sku").asText()).isEqualTo("19");
        assertCandidateOnlyLookup(created, 2);
    }

    @Test
    void bulkProductSkuLookupRetainsDuplicateAndSupplierConflictValidation() throws Exception {
        Supplier supplier = supplier("Bulk duplicate supplier");
        long supplierId = supplier.getId();
        Product existing = product("BULK-DUP-STORED", "Stored supplier code", supplier);
        ProductSupplierSku code = new ProductSupplierSku();
        code.setSupplier(supplier);
        code.setSku("BULK-DUP-SUP");
        existing.replaceSupplierSkus(List.of(code));
        em.persist(existing);
        em.flush();
        em.clear();

        assertThat(bulk(supplierId, item(" BULK-REPEAT ", "DUP-1"), item("BULK-REPEAT", "DUP-2")).status()).isEqualTo(400);
        assertThat(bulk(supplierId, item("BULK-SUP-1", " DUP-SUP "), item("BULK-SUP-2", "DUP-SUP")).status()).isEqualTo(400);
        assertThat(bulk(supplierId, item("BULK-SUP-3", " BULK-DUP-SUP ")).status()).isEqualTo(409);
        assertThat(em.createQuery("select count(p) from Product p where p.sku in ('BULK-REPEAT', 'BULK-SUP-1', 'BULK-SUP-2', 'BULK-SUP-3')", Long.class)
                .getSingleResult()).isZero();
    }

    private void assertCandidateOnlyLookup(Read response, int candidates) {
        var reads = response.sql().stream().filter(sql -> sql.startsWith("select") && sql.contains(" from products ")).toList();
        assertThat(reads).hasSize(1);
        String query = reads.get(0);
        assertThat(query).matches("select [\\w_]+\\.sku from products .* where .*\\.sku in *\\(.*\\)");
        assertThat(query.chars().filter(c -> c == '?').count()).isEqualTo(candidates);
        assertThat(response.sql()).noneMatch(sql -> sql.startsWith("select") && sql.contains("image_data"));
    }

    @SafeVarargs
    private Read bulk(long supplierId, java.util.Map<String, Object>... lines) throws Exception {
        String request = json.writeValueAsString(java.util.Map.of("supplierId", supplierId, "products", List.of(lines)));
        SQL.set(new ArrayList<>());
        try {
            var response = mvc.perform(post("/api/products/bulk").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(request)).andReturn().getResponse();
            JsonNode body = response.getContentAsByteArray().length == 0 ? json.nullNode() : json.readTree(response.getContentAsByteArray());
            return new Read(response.getStatus(), body, List.copyOf(SQL.get()), response.getContentAsByteArray().length);
        } finally {
            SQL.remove();
        }
    }

    private java.util.Map<String, Object> item(String sku, String supplierSku) {
        return java.util.Map.of("sku", sku, "supplierSku", supplierSku, "name", "Bulk fixture", "category", "Fixture",
                "unit", "bottle", "minimumStock", 0, "sellingPrice", 5);
    }

    @Test
    void invoiceHeadersFetchOneBoundedScalarQueryAndOpenOnlySpecifiedInvoiceOrProduct() throws Exception {
        Supplier supplier = supplier("Invoice paging supplier");
        Product keg = product("INVOICE-KEG", "Keg fixture", supplier);
        keg.setUnit("keg");
        keg.setKegSizeLitres(30);
        keg.setImageData(new byte[16 * 1024]);
        em.persist(keg);
        Product bottle = product("INVOICE-BOTTLE", "Bottle fixture", supplier);
        em.persist(bottle);
        var invoices = new ArrayList<Long>();
        for (int i = 0; i < 27; i++) {
            SupplierInvoice invoice = new SupplierInvoice();
            invoice.setSupplier(supplier);
            invoice.setInvoiceDate(LocalDate.of(2088, 1, 15));
            invoice.setInvoiceNumber("PAGE-NO-" + i);
            invoice.setTotal(new BigDecimal("24.00"));
            invoice.getItems().add(line(invoice, keg, "ALT-SKU"));
            if (i == 26) invoice.getItems().add(line(invoice, bottle, "BOTTLE-SKU"));
            em.persist(invoice);
            invoices.add(invoice.getId());
        }
        em.flush();
        em.clear();

        Read first = read("/api/invoices/page");
        assertThat(first.body().path("items").size()).isEqualTo(25);
        assertThat(first.body().path("hasNext").asBoolean()).isTrue();
        assertThat(first.body().at("/items/0/id").asLong()).isEqualTo(invoices.get(26));
        assertThat(first.body().at("/items/0/supplierName").asText()).isEqualTo(supplier.getName());
        assertThat(first.body().at("/items/0/lineCount").asInt()).isEqualTo(2);
        assertThat(first.body().at("/items/0/items").isMissingNode()).isTrue();
        assertThat(first.sql()).hasSize(1).noneMatch(sql -> sql.contains("products") || sql.contains("unit_cost"));
        Read next = read("/api/invoices/page?page=1");
        assertThat(next.body().at("/items/0/id").asLong()).isEqualTo(invoices.get(1));

        Read lines = read("/api/invoices/" + invoices.get(26) + "/lines");
        assertThat(lines.body().size()).isEqualTo(2);
        assertThat(lines.body().at("/0/kegSizeLitres").asInt()).isEqualTo(30);
        assertThat(lines.body().at("/0/supplierSku").asText()).isEqualTo("ALT-SKU");
        assertThat(lines.sql()).hasSize(2).noneMatch(sql -> sql.contains("image_data") || sql.contains("supplier_skus"));
        Read history = read("/api/products/" + bottle.getId() + "/purchases");
        assertThat(history.body().size()).isEqualTo(1);
        assertThat(history.body().at("/0/invoiceId").asLong()).isEqualTo(invoices.get(26));
        assertThat(history.sql()).hasSize(2).noneMatch(sql -> sql.contains("image_data") || sql.contains("supplier_skus"));
        assertThat(read("/api/invoices/999999999/lines").status()).isEqualTo(HttpStatus.NOT_FOUND.value());
    }

    @Test
    void invoiceFiltersApplyBeforePagingAndSearchTreatsPercentLiterally() throws Exception {
        Supplier target = supplier("Filtered supplier");
        Supplier other = supplier("Other filtered supplier");
        var ids = new ArrayList<Long>();
        for (int i = 0; i < 27; i++) {
            SupplierInvoice invoice = new SupplierInvoice();
            invoice.setSupplier(target);
            invoice.setInvoiceDate(LocalDate.of(2088, 3, 10));
            invoice.setInvoiceNumber("FILTER%ITEM-" + i);
            invoice.setTotal(new BigDecimal("10.00"));
            em.persist(invoice);
            ids.add(invoice.getId());
        }
        // Newer unrelated invoices must not crowd out the 27 selected rows.
        for (int i = 0; i < 28; i++) {
            SupplierInvoice invoice = new SupplierInvoice();
            invoice.setSupplier(i % 2 == 0 ? target : other);
            invoice.setInvoiceDate(LocalDate.of(2088, 3, 11));
            invoice.setInvoiceNumber("FILTERXITEM-" + i);
            invoice.setStatus(SupplierInvoice.Status.PAID);
            invoice.setTotal(new BigDecimal("20.00"));
            em.persist(invoice);
        }
        em.flush();
        em.clear();
        String selected = "/api/invoices/page?supplierId=" + target.getId()
                + "&status=PENDING&q=filter%25item&from=2088-03-10&to=2088-03-10";
        Read first = read(selected);
        assertThat(first.status()).isEqualTo(200);
        assertThat(first.body().path("items").size()).isEqualTo(25);
        assertThat(first.body().path("hasNext").asBoolean()).isTrue();
        assertThat(first.body().at("/items/0/id").asLong()).isEqualTo(ids.get(26));
        assertThat(first.sql()).hasSize(1);
        Read last = read(selected + "&page=1");
        assertThat(last.body().path("items").size()).isEqualTo(2);
        assertThat(last.body().at("/items/0/id").asLong()).isEqualTo(ids.get(1));
        assertThat(last.body().path("hasNext").asBoolean()).isFalse();
        assertThat(read("/api/invoices/page?q=filter%25item").body().path("items").size()).isEqualTo(25);
        assertThat(read("/api/invoices/page?supplierId=" + other.getId() + "&status=PENDING").body().path("items").size()).isZero();
        assertThat(read("/api/invoices/page?from=2088-03-11&to=2088-03-10").status()).isEqualTo(400);
    }

    @Test
    @EnabledIfSystemProperty(named = "barstock.inventoryBenchmark", matches = "true")
    void measureLegacyVersusProjectedReadsWithTheSameFixtures() throws Exception {
        Supplier supplier = supplier("Catalog and invoice benchmark");
        for (int i = 0; i < 200; i++) {
            Product product = product("BENCH-" + i, "Benchmark " + i, supplier);
            product.setImageData(new byte[16 * 1024]);
            product.setImageVersion("photo");
            ProductSupplierSku code = new ProductSupplierSku();
            code.setSupplier(supplier);
            code.setSku("BENCH-ALT-" + i);
            product.replaceSupplierSkus(List.of(code));
            em.persist(product);
            SupplierInvoice invoice = new SupplierInvoice();
            invoice.setSupplier(supplier);
            invoice.setInvoiceDate(LocalDate.of(2088, 2, 1));
            invoice.setInvoiceNumber("BENCH-INV-" + i);
            invoice.setTotal(new BigDecimal("48.00"));
            invoice.getItems().add(line(invoice, product, code.getSku()));
            invoice.getItems().add(line(invoice, product, code.getSku()));
            em.persist(invoice);
            if (i == 19 || i == 199) {
                em.flush();
                em.clear();
                int volume = i + 1;
                benchmark(volume, "/api/products", "/api/products/page");
                benchmark(volume, "/api/invoices", "/api/invoices/page");
                supplier = em.getReference(Supplier.class, supplier.getId());
            }
        }
    }

    private void benchmark(int records, String legacy, String paged) throws Exception {
        for (String endpoint : List.of(legacy, paged)) {
            long[] times = new long[15], allocations = new long[15];
            Read response = null;
            var thread = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
            for (int run = -3; run < times.length; run++) {
                em.clear(); // A request never reuses hydrated entities from its predecessor.
                long allocation = thread.getCurrentThreadAllocatedBytes();
                long start = System.nanoTime();
                response = read(endpoint);
                if (run >= 0) {
                    times[run] = System.nanoTime() - start;
                    allocations[run] = thread.getCurrentThreadAllocatedBytes() - allocation;
                }
                assertThat(response.status()).isEqualTo(200);
            }
            java.util.Arrays.sort(times);
            java.util.Arrays.sort(allocations);
            System.out.printf(Locale.ROOT,
                "INVENTORY_BENCH records=%d endpoint=%s sql=%d bytes=%d p50_ms=%.2f p95_ms=%.2f allocations_p50=%d%n",
                records, endpoint, response.sql().size(), response.bytes(), times[7] / 1e6, times[14] / 1e6, allocations[7]);
        }
    }

    private Read read(String uri) throws Exception {
        SQL.set(new ArrayList<>());
        try {
            var response = mvc.perform(get(java.net.URI.create(uri))).andReturn().getResponse();
            JsonNode body = response.getContentAsByteArray().length == 0 ? json.nullNode() : json.readTree(response.getContentAsByteArray());
            return new Read(response.getStatus(), body, List.copyOf(SQL.get()), response.getContentAsByteArray().length);
        } finally {
            SQL.remove();
        }
    }

    private Supplier supplier(String name) {
        Supplier supplier = new Supplier();
        supplier.setName(name);
        em.persist(supplier);
        return supplier;
    }

    private Product product(String sku, String name, Supplier supplier) {
        Product p = new Product();
        p.setSku(sku);
        p.setName(name);
        p.setCategory("Fixture");
        p.setSupplier(supplier);
        return p;
    }

    private SupplierInvoiceItem line(SupplierInvoice invoice, Product product, String sku) {
        SupplierInvoiceItem line = new SupplierInvoiceItem();
        line.setInvoice(invoice);
        line.setProduct(product);
        line.setSupplierSku(sku);
        line.setQuantity(new BigDecimal("2"));
        line.setUnitCost(new BigDecimal("12"));
        line.setLineTotal(new BigDecimal("24"));
        return line;
    }

    private record Read(int status, JsonNode body, List<String> sql, int bytes) {}
}
