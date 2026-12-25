package com.barstock;

import com.barstock.model.Product;
import com.barstock.model.StockMovement;
import com.barstock.repository.ProductRepository;
import com.barstock.repository.StockMovementRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser
class StockReconciliationIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ProductRepository products;
    @Autowired StockMovementRepository movements;

    @Test void newProductReconcilesLitresWithReceiptOrderAndFlagsDivergence() throws Exception {
        long id = createProduct("RECON-KEG");
        mvc.perform(get("/api/products/{id}/reconciliation", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("VERIFIED"))
                .andExpect(jsonPath("$.openingQuantity").value(0)).andExpect(jsonPath("$.expectedQuantity").value(0))
                .andExpect(jsonPath("$.unit").value("L"));
        long supplier = json.readTree(mvc.perform(get("/api/suppliers")).andReturn()
                .getResponse().getContentAsString()).get(0).get("id").asLong();
        receive(id, supplier, "RECON-NEWER-DATE", "2026-10-12", 200);
        receive(id, supplier, "RECON-OLDER-DATE", "2026-10-10", 120);
        mvc.perform(post("/api/products/{id}/adjust", id).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":-1.0000005,\"reason\":\"Test adjustment\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.stock").value(58.999999))
                .andExpect(jsonPath("$.costPrice").value(120));

        mvc.perform(get("/api/products/{id}/movements", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].quantityChange").value(-1.000001))
                .andExpect(jsonPath("$[0].quantityUnit").value("L"))
                .andExpect(jsonPath("$[1].quantityUnit").value("L"));
        mvc.perform(get("/api/products/{id}/purchases", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].unitCost").value(200))
                .andExpect(jsonPath("$[1].unitCost").value(120));
        mvc.perform(get("/api/products/{id}/reconciliation", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("VERIFIED"))
                .andExpect(jsonPath("$.movementTotal").value(58.999999))
                .andExpect(jsonPath("$.currentQuantity").value(58.999999))
                .andExpect(jsonPath("$.expectedQuantity").value(58.999999));

        Product product = products.findById(id).orElseThrow();
        product.setStock(new BigDecimal("61"));
        products.saveAndFlush(product);
        mvc.perform(get("/api/products/{id}/reconciliation", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("MISMATCH"))
                .andExpect(jsonPath("$.currentQuantity").value(61))
                .andExpect(jsonPath("$.expectedQuantity").value(58.999999));
    }

    @Test void neverInfersAnOpeningOrAnOldMovementUnit() throws Exception {
        Product legacy = new Product();
        legacy.setSku("RECON-LEGACY");
        legacy.setName("Legacy stock");
        legacy.setCategory("Wine");
        legacy.setUnit("bottle");
        legacy.setStock(new BigDecimal(7));
        long id = products.saveAndFlush(legacy).getId();
        addLegacyMovement(id);
        mvc.perform(get("/api/products/{id}/reconciliation", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UNKNOWN"))
                .andExpect(jsonPath("$.reason").value("MISSING_OPENING"))
                .andExpect(jsonPath("$.expectedQuantity", nullValue()));
        mvc.perform(get("/api/products/{id}/movements", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].quantityUnit", nullValue()));

        long known = createProduct("RECON-UNKNOWN-MOVE");
        addLegacyMovement(known);
        mvc.perform(get("/api/products/{id}/reconciliation", known))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reason").value("UNDOCUMENTED_MOVEMENT_UNIT"));

        long changed = createProduct("RECON-FORMAT");
        Product p = products.findById(changed).orElseThrow();
        p.setUnit("bottle");
        products.saveAndFlush(p);
        mvc.perform(get("/api/products/{id}/reconciliation", changed))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reason").value("INCOMPATIBLE_UNIT"))
                .andExpect(jsonPath("$.movementTotal", nullValue()));
        mvc.perform(get("/api/products/{id}/reconciliation", 99999999))
                .andExpect(status().isNotFound());
    }

    private long createProduct(String sku) throws Exception {
        return json.readTree(mvc.perform(post("/api/products").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
            {"sku":"%s","name":"Reconciled keg","category":"Beer","unit":"keg","kegSizeLitres":30,
             "minimumStock":0,"sellingPrice":500,"active":true}
            """.formatted(sku))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    private void receive(long product, long supplier, String number, String date, int cost) throws Exception {
        mvc.perform(post("/api/invoices").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
            {"invoiceNumber":"%s","invoiceDate":"%s","supplierId":%d,
             "items":[{"productId":%d,"quantity":1,"unitCost":%d}]}
            """.formatted(number,date,supplier,product,cost))).andExpect(status().isCreated());
    }

    private void addLegacyMovement(long productId) {
        StockMovement legacy = new StockMovement();
        legacy.setProduct(products.findById(productId).orElseThrow());
        legacy.setQuantityChange(BigDecimal.ONE);
        legacy.setMovementType(StockMovement.Type.PURCHASE);
        movements.saveAndFlush(legacy);
    }
}
