package com.barstock;

import com.barstock.service.BusinessCalendar;
import com.barstock.repository.InvoicePaymentRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class InvoicePaymentIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired BusinessCalendar calendar;
    @Autowired InvoicePaymentRepository payments;

    @Test void confirmedPaymentIsAuditedOnceAndNeverReceivesStockAgain() throws Exception {
        JsonNode product = product();
        long productId = product.path("id").asLong();
        JsonNode invoice = invoice(product, "OVERDUE");
        long id = invoice.path("id").asLong();
        JsonNode products = getJson("/api/products");
        JsonNode before = getJson("/api/products/" + productId + "/movements");
        String body = body("BANK-123", true, "12.00", calendar.today().toString());
        mvc.perform(post("/api/invoices/" + id + "/payment").with(user("audit")).with(csrf())
                .contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.paymentDate").value(calendar.today().toString()))
                .andExpect(jsonPath("$.recordedBy").value("audit")).andExpect(jsonPath("$.amount").value(12.00))
                .andExpect(jsonPath("$.previousStatus").value("OVERDUE")).andExpect(jsonPath("$.recordedAt").isString());
        long paymentId = payments.findByInvoiceId(id).orElseThrow().getId();
        mvc.perform(post("/api/invoices/" + id + "/payment").with(user("audit")).with(csrf())
                .contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(paymentId));
        mvc.perform(post("/api/invoices/" + id + "/payment").with(user("audit")).with(csrf())
                .contentType("application/json").content(body("OTHER", true, "12.00", calendar.today().toString())))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/invoices/page").param("q", invoice.path("invoiceNumber").asText()).with(user("audit")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].status").value("PAID"))
                .andExpect(jsonPath("$.items[0].paymentReference").value("BANK-123"));
        assertEquals(products, getJson("/api/products"));
        assertEquals(before, getJson("/api/products/" + productId + "/movements"));
    }

    @Test void rejectsUnconfirmedFutureIncorrectAndLegacyPaidRequests() throws Exception {
        JsonNode product = product();
        long pending = invoice(product, "PENDING").path("id").asLong();
        String today = calendar.today().toString();
        assertEquals(400, submit(pending, body("A", false, "12.00", today)).getResponse().getStatus());
        assertEquals(400, submit(pending, body("A", true, "12.00", calendar.today().plusDays(1).toString())).getResponse().getStatus());
        assertEquals(409, submit(pending, body("A", true, "11.99", today)).getResponse().getStatus());
        assertTrue(payments.findByInvoiceId(pending).isEmpty());
        long legacyPaid = invoice(product, "PAID").path("id").asLong();
        assertEquals(409, submit(legacyPaid, body("A", true, "12.00", today)).getResponse().getStatus());
        assertTrue(payments.findByInvoiceId(legacyPaid).isEmpty());
        mvc.perform(post("/api/invoices/" + pending + "/payment").with(csrf()).contentType("application/json")
                .content(body("A", true, "12.00", today))).andExpect(status().isUnauthorized());
    }

    @Test void concurrentIdenticalRequestsReturnTheOriginalSettlement() throws Exception {
        long id = invoice(product(), "PENDING").path("id").asLong();
        String body = body("CONCURRENT", true, "12.00", calendar.today().toString());
        var executor = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            Callable<MvcResult> action = () -> { start.await(); return submit(id, body); };
            Future<MvcResult> first = executor.submit(action);
            Future<MvcResult> second = executor.submit(action);
            start.countDown();
            var a = first.get(20, TimeUnit.SECONDS).getResponse();
            var b = second.get(20, TimeUnit.SECONDS).getResponse();
            assertEquals(200, a.getStatus()); assertEquals(200, b.getStatus());
            assertEquals(json.readTree(a.getContentAsString()).path("id"), json.readTree(b.getContentAsString()).path("id"));
        } finally { executor.shutdownNow(); }
    }

    private MvcResult submit(long id, String body) throws Exception {
        return mvc.perform(post("/api/invoices/" + id + "/payment").with(user("audit")).with(csrf())
                .contentType("application/json").content(body)).andReturn();
    }
    private String body(String ref, boolean confirmed, String total, String date) {
        return """
                {"paymentDate":"%s","reference":"%s","confirmed":%s,"expectedTotal":%s}
                """.formatted(date, ref, confirmed, total);
    }
    private JsonNode product() throws Exception {
        return java.util.stream.StreamSupport.stream(getJson("/api/products").spliterator(), false)
                .filter(p -> !p.path("supplierSkus").isEmpty()).findFirst().orElseThrow();
    }
    private JsonNode invoice(JsonNode product, String status) throws Exception {
        return json.readTree(mvc.perform(post("/api/invoices").with(user("audit")).with(csrf())
                .contentType("application/json").content("""
                    {"invoiceNumber":"PAY-%s","supplierId":%d,"status":"%s",
                      "items":[{"productId":%d,"quantity":1,"unitCost":12}]}
                    """.formatted(UUID.randomUUID(), product.path("supplierSkus").get(0).path("supplier").path("id").asLong(),
                        status, product.path("id").asLong())))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }
    private JsonNode getJson(String path) throws Exception {
        return json.readTree(mvc.perform(get(path).with(user("audit"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }
}
