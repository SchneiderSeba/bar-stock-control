package com.barstock;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser
class ProductUnitIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test void cannotChangeUnitEvenBeforeAnyStockOrMovement() throws Exception {
        ObjectNode input = input("UNIT-LOCK-EMPTY", "bottle");
        long id = create(input);
        ObjectNode changed = input.deepCopy().put("unit", "case").put("name", "Must not persist");

        mvc.perform(put("/api/products/{id}", id).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(changed.toString()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/products/{id}", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unit").value("bottle"))
                .andExpect(jsonPath("$.name").value("Test format")).andExpect(jsonPath("$.stock").value(0));
        mvc.perform(get("/api/products/{id}/movements", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));

        input.put("name", "Renamed").put("sellingPrice", 15).put("volumeMl", 700);
        mvc.perform(put("/api/products/{id}", id).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(input.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unit").value("bottle"))
                .andExpect(jsonPath("$.name").value("Renamed"))
                .andExpect(jsonPath("$.sellingPrice").value(15))
                .andExpect(jsonPath("$.volumeMl").value(700));
    }

    @Test void cannotRelabelKegAsBottleOrLitresAndStockHistoryRemainsIntact() throws Exception {
        ObjectNode input = input("UNIT-LOCK-KEG", "keg").put("kegSizeLitres", 50);
        long id = create(input);
        long supplier = supplier();
        mvc.perform(post("/api/invoices").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
            {"invoiceNumber":"UNIT-LOCK-RECEIPT","invoiceDate":"2026-10-10","supplierId":%d,
             "items":[{"productId":%d,"quantity":1,"unitCost":100}]}
            """.formatted(supplier, id))).andExpect(status().isCreated());

        for (String unit : new String[]{"bottle", "L"}) {
            ObjectNode changed = input.deepCopy().put("unit", unit).putNull("kegSizeLitres");
            mvc.perform(put("/api/products/{id}", id).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(changed.toString()))
                    .andExpect(status().isBadRequest());
        }
        input.put("name", "Renamed keg").put("minimumStock", 5);
        mvc.perform(put("/api/products/{id}", id).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(input.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unit").value("keg"))
                .andExpect(jsonPath("$.kegSizeLitres").value(50))
                .andExpect(jsonPath("$.name").value("Renamed keg")).andExpect(jsonPath("$.stock").value(50))
                .andExpect(jsonPath("$.costPrice").value(100));

        mvc.perform(get("/api/products/{id}/movements", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].quantityChange").value(50))
                .andExpect(jsonPath("$[0].quantityUnit").value("L"));
        mvc.perform(get("/api/products/{id}/reconciliation", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("VERIFIED"))
                .andExpect(jsonPath("$.currentQuantity").value(50));
    }

    @Test void bulkCreationStillAcceptsChosenUnit() throws Exception {
        mvc.perform(post("/api/products/bulk").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
            {"supplierId":%d,"products":[{"sku":"UNIT-LOCK-BULK","supplierSku":"UNIT-LOCK-BULK",
             "name":"New case","category":"Beer","unit":"case","volumeMl":6000,
             "minimumStock":0,"sellingPrice":30}]}
            """.formatted(supplier())))
                .andExpect(status().isCreated()).andExpect(jsonPath("$[0].unit").value("case"))
                .andExpect(jsonPath("$[0].stock").value(0));
    }

    private ObjectNode input(String sku, String unit) {
        return json.createObjectNode().put("sku", sku).put("name", "Test format").put("category", "Beer")
                .put("unit", unit).put("minimumStock", 0).put("sellingPrice", 10).put("active", true);
    }

    private long create(ObjectNode input) throws Exception {
        return json.readTree(mvc.perform(post("/api/products").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(input.toString()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .get("id").asLong();
    }

    private long supplier() throws Exception {
        JsonNode suppliers = json.readTree(mvc.perform(get("/api/suppliers")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        return suppliers.get(0).get("id").asLong();
    }
}
