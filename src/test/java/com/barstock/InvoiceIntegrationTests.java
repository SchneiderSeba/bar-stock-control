package com.barstock;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser
class InvoiceIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test void purchaseUpdatesStockAndInvoiceCanBeReadOutsideTransaction() throws Exception {
        JsonNode products = json.readTree(mvc.perform(get("/api/products"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode product = java.util.stream.StreamSupport.stream(products.spliterator(), false)
                .filter(item -> !item.path("supplierSkus").isEmpty()).findFirst().orElseThrow();
        long productId = product.get("id").asLong();
        long supplierId = product.get("supplierSkus").get(0).get("supplier").get("id").asLong();
        String body = """
            {"invoiceNumber":"TEST-001","supplierId":%d,"invoiceDate":"2026-09-17",
             "items":[{"productId":%d,"quantity":2,"unitCost":10.50}]}
            """.formatted(supplierId, productId);
        mvc.perform(post("/api/invoices").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        JsonNode invoices = json.readTree(mvc.perform(get("/api/invoices"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode createdInvoice = null;
        for (JsonNode invoice : invoices) {
            if ("TEST-001".equals(invoice.get("invoiceNumber").asText())) {
                createdInvoice = invoice;
                break;
            }
        }
        assertEquals("TEST-001", createdInvoice.get("invoiceNumber").asText());
        assertEquals(21.0, createdInvoice.get("total").asDouble());
        assertEquals(productId, createdInvoice.get("items").get(0).get("product").get("id").asLong());
        JsonNode updated = json.readTree(mvc.perform(get("/api/products"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        for (JsonNode item : updated) {
            if (item.get("id").asLong() == productId) {
                assertEquals(product.get("stock").asDouble() + (product.get("unit").asText().equals("keg") ? 2 * product.get("kegSizeLitres").asInt() : 2), item.get("stock").asDouble());
                assertEquals(10.5, item.get("costPrice").asDouble());
            }
        }
    }

    @Test void invoiceCreatesUnknownProductAndReceivesItsStockAtomically() throws Exception {
        JsonNode suppliers=json.readTree(mvc.perform(get("/api/suppliers"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        long supplierId=suppliers.get(0).get("id").asLong();
        String body="""
            {"invoiceNumber":"NEW-PRODUCT-001","supplierId":%d,"invoiceDate":"2026-09-28",
             "items":[{"quantity":24,"unitCost":1.50,"supplierSku":"NEW-77",
               "newProduct":{"sku":"NEW-77","supplierSku":"NEW-77","name":"Tonic Water",
                 "category":"Mixer","unit":"bottle","volumeMl":200,"minimumStock":6,"sellingPrice":3.50}}]}
            """.formatted(supplierId);
        mvc.perform(post("/api/invoices").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        JsonNode products=json.readTree(mvc.perform(get("/api/products"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode created=null;
        for(JsonNode product:products)if("NEW-77".equals(product.get("sku").asText()))created=product;
        assertEquals("Tonic Water",created.get("name").asText());
        assertEquals(24,created.get("stock").asInt());
        assertEquals("NEW-77",created.get("supplierSkus").get(0).get("sku").asText());
    }

    @Test void kegReceiptReusesLitresInBalanceAndPurchaseMovement() throws Exception {
        JsonNode product = keg();
        long productId = product.path("id").asLong();
        long supplierId = supplierId(product);
        String invoiceNumber = "KEG-" + UUID.randomUUID();
        String body = """
            {"invoiceNumber":"%s","supplierId":%d,
             "items":[{"productId":%d,"quantity":0.75,"unitCost":20}]}
            """.formatted(invoiceNumber, supplierId, productId);

        JsonNode received = json.readTree(mvc.perform(post("/api/invoices").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        long invoiceId = received.path("id").asLong();
        BigDecimal litres = BigDecimal.valueOf(product.path("kegSizeLitres").asInt()).multiply(new BigDecimal("0.75"));
        assertEquals(0, productById(productId).path("stock").decimalValue()
                .compareTo(product.path("stock").decimalValue().add(litres)));
        mvc.perform(get("/api/products/{id}/movements", productId)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].referenceId").value(invoiceId))
                .andExpect(jsonPath("$[0].movementType").value("PURCHASE"))
                .andExpect(jsonPath("$[0].quantityChange").value(litres.doubleValue()));
    }

    @Test void invalidLaterLineRollsBackStockNewProductAndInvoice() throws Exception {
        JsonNode before = keg();
        long productId = before.path("id").asLong();
        long supplierId = supplierId(before);
        JsonNode previousMovements = getJson("/api/products/" + productId + "/movements");
        String identifier = UUID.randomUUID().toString();
        String body = """
            {"invoiceNumber":"%s","supplierId":%d,"items":[
              {"productId":%d,"quantity":1,"unitCost":99.50},
              {"quantity":1,"unitCost":2.00,"newProduct":{"sku":"%s","supplierSku":"%s",
               "name":"Rolled back","category":"Test","unit":"bottle","minimumStock":0,"sellingPrice":4.00}},
              {"productId":%d,"quantity":1,"unitCost":4.00,"supplierSku":"not-assigned"}
            ]}
            """.formatted(identifier, supplierId, productId, identifier, identifier, productId);

        mvc.perform(post("/api/invoices").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        JsonNode after = productById(productId);
        assertEquals(before.path("stock"), after.path("stock"));
        assertEquals(before.path("costPrice"), after.path("costPrice"));
        assertEquals(previousMovements, getJson("/api/products/" + productId + "/movements"));
        assertFalse(java.util.stream.StreamSupport.stream(getJson("/api/products").spliterator(), false)
                .anyMatch(p -> identifier.equals(p.path("sku").asText())));
        assertFalse(java.util.stream.StreamSupport.stream(getJson("/api/invoices").spliterator(), false)
                .anyMatch(i -> identifier.equals(i.path("invoiceNumber").asText())));
    }

    @Test void roundEachPersistedLineBeforeSummingAndKeepStockPrecision() throws Exception {
        JsonNode product = keg();
        long productId = product.path("id").asLong();
        String invoiceNumber = "ROUND-" + UUID.randomUUID();
        String body = """
            {"invoiceNumber":"%s","supplierId":%d,"items":[
                {"productId":%d,"quantity":0.335,"unitCost":1.00},
                {"productId":%d,"quantity":0.335,"unitCost":1.00}
            ]}
            """.formatted(invoiceNumber, supplierId(product), productId, productId);
        JsonNode saved = json.readTree(mvc.perform(post("/api/invoices").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.total").value(0.68))
                .andExpect(jsonPath("$.items[0].lineTotal").value(0.34))
                .andReturn().getResponse().getContentAsString());
        long id = saved.path("id").asLong();
        mvc.perform(get("/api/invoices/{id}/lines", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].quantity").value(0.335))
                .andExpect(jsonPath("$[0].lineTotal").value(0.34))
                .andExpect(jsonPath("$[1].lineTotal").value(0.34));
        JsonNode persisted = java.util.stream.StreamSupport.stream(getJson("/api/invoices").spliterator(), false)
                .filter(i -> i.path("id").asLong() == id).findFirst().orElseThrow();
        assertEquals(0.68, persisted.path("total").asDouble());
        BigDecimal stockGain = new BigDecimal("0.670").multiply(BigDecimal.valueOf(product.path("kegSizeLitres").asInt()));
        assertEquals(0, productById(productId).path("stock").decimalValue()
                .compareTo(product.path("stock").decimalValue().add(stockGain)));
    }

    @Test void invalidPrecisionAndOverflowFailWithoutReceivingInventory() throws Exception {
        JsonNode product = keg();
        long id = product.path("id").asLong();
        JsonNode movements = getJson("/api/products/" + id + "/movements");
        for (String[] values : new String[][]{{"0.0001","1"},{"1","1.001"},{"999999999.999","9999999999.99"}}) {
            String body = """
                {"invoiceNumber":"%s","supplierId":%d,"items":[{"productId":%d,"quantity":%s,"unitCost":%s}]}
                """.formatted(UUID.randomUUID(), supplierId(product), id, values[0], values[1]);
            mvc.perform(post("/api/invoices").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        assertEquals(product.path("stock"), productById(id).path("stock"));
        assertEquals(product.path("costPrice"), productById(id).path("costPrice"));
        assertEquals(movements, getJson("/api/products/" + id + "/movements"));
    }

    private JsonNode keg() throws Exception {
        return java.util.stream.StreamSupport.stream(getJson("/api/products").spliterator(), false)
                .filter(p -> "keg".equals(p.path("unit").asText()) && !p.path("supplierSkus").isEmpty())
                .findFirst().orElseThrow();
    }

    private long supplierId(JsonNode product) {
        return product.path("supplierSkus").path(0).path("supplier").path("id").asLong();
    }

    private JsonNode productById(long id) throws Exception {
        return java.util.stream.StreamSupport.stream(getJson("/api/products").spliterator(), false)
                .filter(p -> p.path("id").asLong() == id).findFirst().orElseThrow();
    }

    private JsonNode getJson(String path) throws Exception {
        return json.readTree(mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
}
