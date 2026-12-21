package com.barstock;
import com.fasterxml.jackson.databind.*;
import com.barstock.model.StockMovement;
import com.barstock.repository.ProductRepository;
import com.barstock.repository.StockMovementRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@SpringBootTest @AutoConfigureMockMvc @WithMockUser
class ProductDetailsIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Test void stockHistoryIsFilteredOrderedAndHasInvoiceReferences() throws Exception {
        String body="""
            {"sku":"DETAILS-TEST","name":"Details test","category":"Beer","unit":"keg","kegSizeLitres":30,
             "minimumStock":0,"sellingPrice":100,"active":true}
            """;
        long id=json.readTree(mvc.perform(post("/api/products").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(get("/api/products/"+id+"/movements")).andExpect(status().isOk()).andExpect(content().json("{\"items\":[],\"nextCursor\":null}"));
        long supplier=json.readTree(mvc.perform(get("/api/suppliers")).andReturn().getResponse().getContentAsString()).get(0).get("id").asLong();
        mvc.perform(post("/api/invoices").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
            {"invoiceNumber":"DETAILS-INVOICE","supplierId":%d,"items":[{"productId":%d,"quantity":2,"unitCost":50}]}
            """.formatted(supplier,id))).andExpect(status().isCreated());
        mvc.perform(post("/api/products/"+id+"/adjust").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":-1,\"reason\":\"Details consumption\"}"))
            .andExpect(status().isOk());
        mvc.perform(get("/api/products/"+id+"/movements")).andExpect(status().isOk())
            .andExpect(jsonPath("$.items.length()").value(2)).andExpect(jsonPath("$.items[0].movementType").value("ADJUSTMENT"))
            .andExpect(jsonPath("$.items[0].quantityChange").value(-1)).andExpect(jsonPath("$.items[0].product").doesNotExist())
            .andExpect(jsonPath("$.items[1].movementType").value("PURCHASE")).andExpect(jsonPath("$.items[1].quantityChange").value(60))
            .andExpect(jsonPath("$.items[1].referenceType").value("INVOICE")).andExpect(jsonPath("$.items[1].referenceId").isNumber());
        mvc.perform(get("/api/products/999999/movements")).andExpect(status().isNotFound());
        mvc.perform(get("/products/"+id)).andExpect(status().isOk()).andExpect(forwardedUrl("/index.html"));
    }
    @Autowired ProductRepository products;
    @Autowired StockMovementRepository movements;
    @Autowired JdbcTemplate jdbc;

    @Test void pagingKeepsTimestampTiesStableAndReconciliationUsesAllMovements() throws Exception {
        long id = createProduct("DETAILS-PAGED");
        long otherId = createProduct("DETAILS-OTHER");
        var product = products.findById(id).orElseThrow();
        product.setStock(BigDecimal.valueOf(55));
        products.saveAndFlush(product);

        var expected = new ArrayList<Long>();
        for (int i = 0; i < 55; i++) {
            var movement = movements.save(StockMovement.record(product, StockMovement.Type.ADJUSTMENT, BigDecimal.ONE, "Fixture"));
            expected.add(movement.getId());
        }
        // Force ties across both page edges; ID is the stable second sort key.
        jdbc.update("update stock_movements set created_at = ? where product_id = ?",
                java.sql.Timestamp.from(java.time.Instant.parse("2026-01-01T10:00:00Z")), id);
        expected.sort(Comparator.reverseOrder());
        movements.save(StockMovement.record(products.findById(otherId).orElseThrow(),
                StockMovement.Type.ADJUSTMENT, BigDecimal.ONE, "Different product"));

        var first = page(id, null);
        assertEquals(25, first.path("items").size());
        String cursor = first.path("nextCursor").asText();
        var later = movements.save(StockMovement.record(product, StockMovement.Type.ADJUSTMENT, BigDecimal.ONE, "Concurrent insert"));
        mvc.perform(get("/api/products/{id}/reconciliation", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.movementTotal").value(56));

        var second = page(id, cursor);
        assertEquals(25, second.path("items").size());
        var third = page(id, second.path("nextCursor").asText());
        assertEquals(5, third.path("items").size());
        assertEquals(true, third.path("nextCursor").isNull());

        var observed = new ArrayList<Long>();
        for (var batch : java.util.List.of(first, second, third)) {
            batch.path("items").forEach(row -> observed.add(row.path("id").asLong()));
        }
        assertEquals(expected, observed);
        assertNotEquals(later.getId(), observed.get(0));
        assertEquals(later.getId().longValue(), page(id, null).path("items").get(0).path("id").asLong());

        mvc.perform(get("/api/products/{id}/movements", id).param("after", "malformed"))
                .andExpect(status().isBadRequest());
    }

    private long createProduct(String sku) throws Exception {
        var result = mvc.perform(post("/api/products").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
                {"sku":"%s","name":"Paged movements","category":"Test","unit":"bottle",
                 "minimumStock":0,"sellingPrice":10,"active":true}
                """.formatted(sku))).andExpect(status().isCreated()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).path("id").asLong();
    }

    private JsonNode page(long id, String cursor) throws Exception {
        var request = get("/api/products/{id}/movements", id);
        if (cursor != null) request.param("after", cursor);
        var result = mvc.perform(request).andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }
}
