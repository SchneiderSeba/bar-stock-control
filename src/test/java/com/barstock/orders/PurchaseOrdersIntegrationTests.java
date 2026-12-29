package com.barstock.orders;

import com.barstock.service.BusinessCalendar;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import java.util.UUID;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @WithMockUser(username="orders-test@example.invalid",roles="ADMIN")
class PurchaseOrdersIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired BusinessCalendar calendar;
    @MockitoBean OrderMail mail;

    private JsonNode supplier(String label)throws Exception{
        return json.readTree(mvc.perform(post("/api/suppliers").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\""+label+"\",\"email\":\"supplier@example.invalid\"}")).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }
    private long product(long a,long b,String label)throws Exception{
        var body="""
            {"sku":"%s","name":"Synthetic & Ale","category":"Beer","unit":"keg","kegSizeLitres":30,
             "minimumStock":0,"sellingPrice":500,"active":true,
             "supplierSkus":[{"supplierId":%d,"sku":"001-A"},{"supplierId":%d,"sku":"001-B"},{"supplierId":%d,"sku":"OTHER"}]}
            """.formatted(label,a,a,b);
        return json.readTree(mvc.perform(post("/api/products").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(body)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
    }
    private ObjectNode request(long supplier,long product){
        return json.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("supplierId",supplier)
            .put("deliveryDate",calendar.today().plusDays(1).toString()).put("customerName","Example venue")
            .put("customerNumber","007").put("deliveryAddress","1 Example Street").put("phone","1234")
            .put("replyTo","venue@example.invalid").put("comment","=SUM(1,2) <img src=x>");
    }
    private void line(ObjectNode body,long product,String sku,String qty,String price){
        var items=body.withArray("items");
        items.addObject().put("productId",product).put("supplierSku",sku).put("quantity",new java.math.BigDecimal(qty)).put("unitPrice",new java.math.BigDecimal(price));
    }
    private JsonNode create(ObjectNode body)throws Exception{
        return json.readTree(mvc.perform(post("/api/purchase-orders").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }
    @Test void orderSnapshotsEveryOfferAndDocumentsAndNeverChangesStockOrSendsTwice()throws Exception{
        long a=supplier("Order supplier A").get("id").asLong(),b=supplier("Order supplier B").get("id").asLong();
        long product=product(a,b,"PO-SYNTHETIC");
        mvc.perform(get("/api/purchase-orders/catalog/"+a)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/purchase-orders/catalog/"+a).with(user("ordinary").roles("USER"))).andExpect(status().isForbidden());
        var body=request(a,product);line(body,product,"001-A","2","10.25");line(body,product,"001-B","1","20.50");
        var created=create(body);String id=created.get("id").asText();
        assertEquals("DRAFT",created.get("status").asText());
        assertEquals(41,created.get("order").get("total").asDouble());
        assertEquals(id,create(body).get("id").asText());
        var modified=body.deepCopy();modified.put("comment","Different");
        mvc.perform(post("/api/purchase-orders").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(modified.toString())).andExpect(status().isConflict());
        var wrong=request(a,product);line(wrong,product,"OTHER","1","1");
        mvc.perform(post("/api/purchase-orders").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(wrong.toString())).andExpect(status().isBadRequest());
        var fractional=request(a,product);line(fractional,product,"001-A","1.5","1");
        mvc.perform(post("/api/purchase-orders").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(fractional.toString())).andExpect(status().isBadRequest());
        var expired=request(a,product).put("deliveryDate",calendar.today().minusDays(1).toString());line(expired,product,"001-A","1","1");
        mvc.perform(post("/api/purchase-orders").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(expired.toString())).andExpect(status().isBadRequest());
        byte[] csv=mvc.perform(get("/api/purchase-orders/"+id+"/documents/csv")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        byte[] pdf=mvc.perform(get("/api/purchase-orders/"+id+"/documents/pdf")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        String csvText=new String(csv,java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(csvText.startsWith("index,product_code,product_name,quantity,unit,unit_price,total_price,customer_number,order_number,customer_name,comments,requested_delivery_date,delivery_address,order_phone_number,reply_to"));
        assertTrue(csvText.contains("\"001-A\""));
        assertTrue(csvText.contains("\"001-B\""));
        assertTrue(csvText.contains("'=SUM(1,2)"));
        try(var doc=Loader.loadPDF(pdf)){String text=new PDFTextStripper().getText(doc);assertTrue(text.contains("001-A"));assertTrue(text.contains("001-B"));assertTrue(text.contains("41.00"));}
        mvc.perform(put("/api/suppliers/"+a).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Changed supplier A\",\"email\":\"new@example.invalid\"}")).andExpect(status().isOk());
        mvc.perform(get("/api/purchase-orders/"+id)).andExpect(jsonPath("$.order.recipient").value("supplier@example.invalid"));
        String endpoint="/api/purchase-orders/"+id+"/send";
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"confirmed\":false,\"expectedRecipient\":\"supplier@example.invalid\"}")).andExpect(status().isBadRequest());
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"confirmed\":true,\"expectedRecipient\":\"new@example.invalid\"}")).andExpect(status().isBadRequest());
        when(mail.disabledReason()).thenReturn("Disabled");
        String confirm="{\"confirmed\":true,\"expectedRecipient\":\"supplier@example.invalid\"}";
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(status().isConflict());
        when(mail.disabledReason()).thenReturn(null);
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(jsonPath("$.status").value("SENT"));
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(jsonPath("$.status").value("SENT"));
        var html=ArgumentCaptor.forClass(String.class);var csvSent=ArgumentCaptor.forClass(byte[].class);var pdfSent=ArgumentCaptor.forClass(byte[].class);
        verify(mail,times(1)).send(any(),html.capture(),csvSent.capture(),pdfSent.capture());
        assertArrayEquals(csv,csvSent.getValue());assertArrayEquals(pdf,pdfSent.getValue());
        assertTrue(html.getValue().contains("&lt;img src=x&gt;"));assertFalse(html.getValue().contains("<img"));
        mvc.perform(get("/api/products/"+product)).andExpect(jsonPath("$.stock").value(0));
    }
    @Test void uncertainDeliveryCannotBeRetried()throws Exception{
        long a=supplier("Uncertain supplier A").get("id").asLong(),b=supplier("Uncertain supplier B").get("id").asLong();
        long product=product(a,b,"PO-UNCERTAIN");var input=request(a,product);line(input,product,"001-A","1","2");
        String id=create(input).get("id").asText();
        doThrow(new java.io.IOException("simulated failure after acceptance")).when(mail).send(any(),anyString(),any(),any());
        String confirm="{\"confirmed\":true,\"expectedRecipient\":\"supplier@example.invalid\"}";
        mvc.perform(post("/api/purchase-orders/"+id+"/send").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(jsonPath("$.status").value("UNCERTAIN"));
        mvc.perform(post("/api/purchase-orders/"+id+"/send").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(jsonPath("$.status").value("UNCERTAIN"));
        verify(mail,times(1)).send(any(),anyString(),any(),any());
    }

    @Test void concurrentSendClaimsExactlyOnce() throws Exception {
        long a=supplier("Concurrent supplier A").get("id").asLong(),b=supplier("Concurrent supplier B").get("id").asLong();
        long product=product(a,b,"PO-CONCURRENT");var input=request(a,product);line(input,product,"001-A","1","2");
        String id=create(input).get("id").asText();
        var entered=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        doAnswer(invocation->{
            entered.countDown();
            if(!release.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("Test timeout");
            return null;
        }).when(mail).send(any(),anyString(),any(),any());
        var executor=java.util.concurrent.Executors.newFixedThreadPool(2);
        String endpoint="/api/purchase-orders/"+id+"/send";
        String confirm="{\"confirmed\":true,\"expectedRecipient\":\"supplier@example.invalid\"}";
        try {
            var first=executor.submit(()->mvc.perform(post(endpoint).with(user("orders-test@example.invalid").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(jsonPath("$.status").value("SENT")));
            assertTrue(entered.await(10,java.util.concurrent.TimeUnit.SECONDS),"First request did not claim SMTP");
            var second=executor.submit(()->mvc.perform(post(endpoint).with(user("orders-test@example.invalid").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(jsonPath("$.status").value("SENDING")));
            second.get(10,java.util.concurrent.TimeUnit.SECONDS);
            release.countDown();
            first.get(10,java.util.concurrent.TimeUnit.SECONDS);
            verify(mail,times(1)).send(any(),anyString(),any(),any());
        } finally {release.countDown();executor.shutdownNow();}
    }

    @Test void emailOutageLeavesDraftAndExplicitPreSendRejectionIsRecoverable()throws Exception{
        long a=supplier("Offline supplier A").get("id").asLong(),b=supplier("Offline supplier B").get("id").asLong();
        long product=product(a,b,"PO-OFFLINE");var input=request(a,product);line(input,product,"001-A","1","2");
        String id=create(input).get("id").asText();
        String confirm="{\"confirmed\":true,\"expectedRecipient\":\"supplier@example.invalid\"}";
        String endpoint="/api/purchase-orders/"+id+"/send";
        when(mail.availabilityReason()).thenReturn("Servicio no disponible");
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(status().isServiceUnavailable());
        mvc.perform(get("/api/purchase-orders/"+id)).andExpect(jsonPath("$.status").value("DRAFT"));
        mvc.perform(get("/api/purchase-orders/"+id+"/documents/pdf")).andExpect(status().isOk());
        verify(mail,never()).send(any(),anyString(),any(),any());
        when(mail.availabilityReason()).thenReturn(null);
        doThrow(new OrderMail.SendFailure("busy",true)).doNothing().when(mail).send(any(),anyString(),any(),any());
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm))
            .andExpect(jsonPath("$.status").value("DRAFT")).andExpect(jsonPath("$.sendErrorCode").value("busy"));
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm))
            .andExpect(jsonPath("$.status").value("SENT"));
        verify(mail,times(2)).send(any(),anyString(),any(),any());
    }

    @Test void demoNeverAllowsSmtpEvenWhenEnabled()throws Exception{
        mvc.perform(get("/api/purchase-orders/settings").header("X-BarStock-Workspace","demo")).andExpect(status().isOk())
            .andExpect(jsonPath("$.disabledReason").value("Área de prueba: nunca se envían correos a proveedores."));
        mvc.perform(get("/api/purchase-orders/settings").with(user("ordinary").roles("USER"))).andExpect(status().isForbidden());
        verifyNoInteractions(mail);
    }
}
