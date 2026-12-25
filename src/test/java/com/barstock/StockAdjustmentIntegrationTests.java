package com.barstock;

import com.barstock.model.Product;
import com.barstock.repository.ProductRepository;
import com.barstock.repository.StockMovementRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class StockAdjustmentIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ProductRepository products;
    @Autowired StockMovementRepository movements;

    @Test void retryAfterLostResponseReturnsSameMovementAndSeparateIntentAppliesOnce() throws Exception {
        long id = createProduct();
        UUID key = UUID.randomUUID();
        String body = body(key, "-2.000000", "Rotura", "actor");
        MvcResult first = submit(id, body, "actor");
        assertEquals(200, first.getResponse().getStatus());
        var receipt = json.readTree(first.getResponse().getContentAsString());
        assertEquals(8, stock(id), 0);
        // Same intent recovers the original receipt; no second deduction.
        assertEquals(receipt, json.readTree(submit(id,body(key, "-2", " Rotura ", "actor"),"actor").getResponse().getContentAsString()));
        assertEquals(409, submit(id,body(key, "-1", "Rotura", "actor"),"actor").getResponse().getStatus());
        assertEquals(409, submit(id,body(key, "-2", "Cambio", "actor"),"actor").getResponse().getStatus());
        assertEquals(409, submit(id,body(key, "-2", "Rotura", "other"),"other").getResponse().getStatus());
        assertEquals(409, submit(id,body(key, "-2", "Rotura", "actor"),"other").getResponse().getStatus());
        long otherId = createProduct();
        assertEquals(409, submit(otherId,body(key, "-2", "Rotura", "actor"),"actor").getResponse().getStatus());
        assertEquals(10,stock(otherId),0);
        assertEquals(8, stock(id),0);
        assertEquals(1,movements.findAllByProductIdOrderByCreatedAtDescIdDesc(id).size());
        var next = submit(id,body(UUID.randomUUID(), "-2", "Rotura", "actor"),"actor");
        assertEquals(200,next.getResponse().getStatus());
        assertNotEquals(receipt.path("movementId"),json.readTree(next.getResponse().getContentAsString()).path("movementId"));
        assertEquals(6,stock(id),0);
        assertEquals(2,movements.findAllByProductIdOrderByCreatedAtDescIdDesc(id).size());
    }

    @Test void concurrentIdenticalRequestsReturnOriginalReceipt() throws Exception {
        long id = createProduct();
        String body = body(UUID.randomUUID(), "-2","Concurrente","actor");
        var executor = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            Callable<MvcResult> action = () -> { start.await(); return submit(id,body,"actor"); };
            var first = executor.submit(action);
            var second = executor.submit(action);
            start.countDown();
            var a = first.get(20,TimeUnit.SECONDS).getResponse();
            var b = second.get(20,TimeUnit.SECONDS).getResponse();
            assertEquals(200,a.getStatus()); assertEquals(200,b.getStatus());
            assertEquals(json.readTree(a.getContentAsString()),json.readTree(b.getContentAsString()));
            assertEquals(8,stock(id),0);
            assertEquals(1,movements.findAllByProductIdOrderByCreatedAtDescIdDesc(id).size());
        } finally {executor.shutdownNow();}
    }

    @Test void rejectsMissingReasonPositiveStockAndInsufficientStockWithoutMutation() throws Exception {
        long id=createProduct();
        for(String invalid : new String[]{body(UUID.randomUUID(),"-2"," ","actor"),
            body(UUID.randomUUID(),"2","Motivo","actor"),body(UUID.randomUUID(),"-11","Motivo","actor"),
            body(UUID.randomUUID(),"-0.0000001","Motivo","actor")}) {
            assertEquals(422,submit(id,invalid,"actor").getResponse().getStatus());
        }
        mvc.perform(post("/api/products/"+id+"/adjust").with(user("actor")).with(csrf())
            .contentType("application/json").content("{\"quantity\":-2}")).andExpect(status().isBadRequest());
        assertEquals(10,stock(id),0);
        assertTrue(movements.findAllByProductIdOrderByCreatedAtDescIdDesc(id).isEmpty());
    }

    private MvcResult submit(long id,String body,String actor) throws Exception {
        return mvc.perform(post("/api/products/"+id+"/adjust/idempotent").with(user(actor)).with(csrf())
            .contentType("application/json").content(body)).andReturn();
    }
    private String body(UUID id,String quantity,String reason,String expectedActor){
        return """
            {"requestId":"%s","quantity":%s,"reason":"%s","expectedActor":"%s"}
            """.formatted(id,quantity,reason,expectedActor);
    }
    private long createProduct(){
        var product = new Product(); product.setSku("ADJ-"+UUID.randomUUID()); product.setName("Test stock");
        product.setCategory("Test"); product.setUnit("bottle");product.setStock(BigDecimal.TEN);
        product.recordStockOpening();
        return products.saveAndFlush(product).getId();
    }
    private double stock(long id){return products.findById(id).orElseThrow().getStock().doubleValue();}
}
