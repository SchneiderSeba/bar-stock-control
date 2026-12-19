package com.barstock;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
}
