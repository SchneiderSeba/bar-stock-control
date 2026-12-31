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
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean BusinessCalendar calendar;
    @Autowired com.barstock.repository.PurchaseOrderRepository orders;
    @MockitoBean OrderMail mail;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean com.barstock.telemetry.MyAdminTelemetry telemetry;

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
    private long location(String name,String address)throws Exception {
        return json.readTree(mvc.perform(post("/api/locations").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(json.createObjectNode().put("name",name).put("address",address).toString()))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asLong();
    }
    private ObjectNode request(long supplier,long product)throws Exception {
        return json.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("supplierId",supplier)
            .put("locationId",location("Example venue","1 Example Street"))
            .put("deliveryDate",calendar.today().plusDays(1).toString()).put("customerName","Fake browser name")
            .put("customerNumber","007").put("deliveryAddress","Fake browser address").put("phone","1234")
            .put("replyTo","venue@example.invalid").put("comment","=SUM(1,2) <img src=x>");
    }
    private void line(ObjectNode body,long product,String sku,String qty,String price){
        var items=body.withArray("items");
        items.addObject().put("productId",product).put("supplierSku",sku).put("quantity",new java.math.BigDecimal(qty)).put("unitPrice",new java.math.BigDecimal(price));
    }
    private JsonNode create(ObjectNode body)throws Exception{
        return json.readTree(mvc.perform(post("/api/purchase-orders").with(user("orders-test@example.invalid").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }
    @Test void orderSnapshotsEveryOfferAndDocumentsAndNeverChangesStockOrSendsTwice()throws Exception{
        long a=supplier("Order supplier A").get("id").asLong(),b=supplier("Order supplier B").get("id").asLong();
        long product=product(a,b,"PO-SYNTHETIC");
        mvc.perform(get("/api/purchase-orders/catalog/"+a)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/purchase-orders/catalog/"+a).with(user("ordinary").roles("USER"))).andExpect(status().isForbidden());
        long secondProduct=json.readTree(mvc.perform(post("/api/products").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"sku":"PO-SYNTHETIC-SECOND","name":"Synthetic Tonic","category":"Drinks","unit":"bottle","minimumStock":0,"sellingPrice":4,"active":true,
                "supplierSkus":[{"supplierId":%d,"sku":"TONIC"}]}
                """.formatted(a))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asLong();
        when(mail.defaultReplyTo()).thenReturn("manager@example.invalid");
        var body=request(a,product);line(body,product,"001-A","2","10.25");line(body,product,"001-B","1","20.50");
        body.withArray("items").addObject().put("productId",secondProduct).put("supplierSku","TONIC").put("quantity",3);
        var created=create(body);String id=created.get("id").asText();
        assertEquals("DRAFT",created.get("status").asText());
        var order=created.path("order");assertTrue(order.path("total").isNull());assertEquals(3,order.path("lines").size());
        assertEquals("Example venue",order.path("customerName").asText());assertEquals("1 Example Street",order.path("deliveryAddress").asText());
        assertEquals("manager@example.invalid",order.path("replyTo").asText());
        String number=order.path("number").asText();assertTrue(number.matches("PO[0-9A-Z]{4}[0-9]{6}[A-Z]"));assertEquals("000001",number.substring(6,12));
        assertEquals(id,create(body).get("id").asText());
        mvc.perform(put("/api/locations/"+body.path("locationId").asLong()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Changed venue\",\"address\":\"2 Changed Street\"}")).andExpect(status().isOk());
        assertEquals(number,create(body).path("order").path("number").asText());
        mvc.perform(get("/api/purchase-orders/"+id)).andExpect(jsonPath("$.order.customerName").value("Example venue")).andExpect(jsonPath("$.order.deliveryAddress").value("1 Example Street"))
            .andExpect(jsonPath("$.destinationChangedReason").value(org.hamcrest.Matchers.containsString("local")));
        var next=body.deepCopy();next.put("requestId",UUID.randomUUID().toString());
        var nextOrder=create(next).path("order");
        assertEquals("000002",nextOrder.path("number").asText().substring(6,12));assertEquals("Changed venue",nextOrder.path("customerName").asText());
        var missing=body.deepCopy();missing.put("requestId",UUID.randomUUID().toString()).remove("locationId");
        mvc.perform(post("/api/purchase-orders").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(missing.toString())).andExpect(status().isBadRequest());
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
        assertTrue(csvText.contains("'=SUM(1,2)"));assertTrue(csvText.contains("\"keg (30 L)\",\"\",\"\""));
        assertTrue(csvText.contains("\"TONIC\""));assertFalse(csvText.contains("€"));
        try(var doc=Loader.loadPDF(pdf)){String text=new PDFTextStripper().getText(doc);assertTrue(text.contains("001-A"));assertTrue(text.contains("001-B"));assertTrue(text.contains("TONIC"));assertTrue(text.contains("Example venue"));assertFalse(text.contains("Unit price"));assertFalse(text.contains("41.00"));}
        mvc.perform(put("/api/suppliers/"+a).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Changed supplier A\",\"email\":\"new@example.invalid\"}")).andExpect(status().isOk());
        mvc.perform(get("/api/purchase-orders/"+id)).andExpect(jsonPath("$.order.recipient").value("supplier@example.invalid"));
        String endpoint="/api/purchase-orders/"+id+"/send";
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"confirmed\":false,\"expectedRecipient\":\"supplier@example.invalid\"}")).andExpect(status().isBadRequest());
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"confirmed\":true,\"expectedRecipient\":\"new@example.invalid\"}")).andExpect(status().isBadRequest());
        String confirm="{\"confirmed\":true,\"expectedRecipient\":\"supplier@example.invalid\"}";
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(status().isConflict());
        verify(mail,never()).send(any(),anyString(),any(),any());
        // Restoring the exact snapshot destination makes it current again; the original documents still apply.
        mvc.perform(put("/api/suppliers/"+a).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Order supplier A\",\"email\":\"supplier@example.invalid\"}")).andExpect(status().isOk());
        mvc.perform(put("/api/locations/"+body.path("locationId").asLong()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Example venue\",\"address\":\"1 Example Street\"}")).andExpect(status().isOk());
        when(mail.disabledReason()).thenReturn("Disabled");
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(status().isConflict());
        when(mail.disabledReason()).thenReturn(null);
        when(mail.send(any(),anyString(),any(),any())).thenReturn(UUID.randomUUID().toString());
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(jsonPath("$.status").value("SENT"));
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(jsonPath("$.status").value("SENT"));
        var html=ArgumentCaptor.forClass(String.class);var csvSent=ArgumentCaptor.forClass(byte[].class);var pdfSent=ArgumentCaptor.forClass(byte[].class);
        verify(mail,times(1)).send(any(),html.capture(),csvSent.capture(),pdfSent.capture());
        verify(telemetry,times(2)).event("orders_created");
        verify(telemetry,times(1)).event("orders_sent");
        verify(telemetry,never()).event("orders_failed");
        assertArrayEquals(csv,csvSent.getValue());assertArrayEquals(pdf,pdfSent.getValue());
        assertTrue(html.getValue().contains("&lt;img src=x&gt;"));assertFalse(html.getValue().contains("<img"));
        assertTrue(html.getValue().contains(">Example venue</h1>"));assertTrue(html.getValue().contains("please contact the Bar Manager:"));
        assertTrue(html.getValue().contains("manager@example.invalid"));assertFalse(html.getValue().contains("Unit price"));
        mvc.perform(get("/api/purchase-orders/"+id+"/documents/pdf")).andExpect(header().string("Content-Disposition","attachment; filename=\""+number+"-order.pdf\""));
        mvc.perform(get("/api/products/"+product)).andExpect(jsonPath("$.stock").value(0));
    }
    record OldIntent(long supplierId,java.time.LocalDate deliveryDate,String customerName,String customerNumber,
            String deliveryAddress,String phone,String replyTo,String comment,java.util.List<PurchaseOrders.Selection> items){}
    @Test void historicalLegacyOrderStillRecoversAndReturnsOriginalBytes()throws Exception{
        String id=UUID.randomUUID().toString();var date=calendar.today().plusDays(1);
        var item=new PurchaseOrders.Selection(1L,"LEGACY-SKU",new java.math.BigDecimal("1"),new java.math.BigDecimal("4.25"));
        var intent=new OldIntent(1L,date,"Original venue","","Original address","","venue@example.invalid","",java.util.List.of(item));
        String hash=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(intent)));
        var snapshot=new PurchaseOrders.Snapshot("BS-"+id.toUpperCase(java.util.Locale.ROOT),1L,"Legacy supplier","supplier@example.invalid",date,
            "Original venue","","Original address","","venue@example.invalid","",
            java.util.List.of(new PurchaseOrders.Line(1L,"LEGACY-SKU","Original item",java.math.BigDecimal.ONE,"each",new java.math.BigDecimal("4.25"),new java.math.BigDecimal("4.25"))),new java.math.BigDecimal("4.25"),null);
        ObjectNode stored=json.valueToTree(snapshot);stored.remove("locationId");
        var docs=OrderDocuments.create(snapshot);
        orders.saveAndFlush(new com.barstock.model.PurchaseOrder(id,hash,"orders-test@example.invalid",calendar.now(),stored.toString(),docs.html(),docs.csv(),java.util.Base64.getEncoder().encodeToString(docs.pdf())));
        var retry=json.valueToTree(intent);((ObjectNode)retry).put("requestId",id);
        assertEquals(snapshot.number(),create((ObjectNode)retry).path("order").path("number").asText());
        mvc.perform(get("/api/purchase-orders/"+id)).andExpect(jsonPath("$.order.total").value(4.25));
        assertArrayEquals(docs.pdf(),mvc.perform(get("/api/purchase-orders/"+id+"/documents/pdf")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertEquals(docs.csv(),mvc.perform(get("/api/purchase-orders/"+id+"/documents/csv")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }
    @Test void staleDestinationRequiresNewExplicitDraftAndPreservesOriginal()throws Exception{
        long a=supplier("Stale destination A").path("id").asLong(),b=supplier("Stale destination B").path("id").asLong();
        long product=product(a,b,"PO-STALE-DESTINATION");var input=request(a,product);
        line(input,product,"001-A","2","10");var old=create(input);String id=old.path("id").asText();
        String endpoint="/api/purchase-orders/"+id+"/send";
        String confirm="{\"confirmed\":true,\"expectedRecipient\":\"supplier@example.invalid\"}";
        long local=input.path("locationId").asLong();
        byte[] pdf=mvc.perform(get("/api/purchase-orders/"+id+"/documents/pdf")).andReturn().getResponse().getContentAsByteArray();
        byte[] csv=mvc.perform(get("/api/purchase-orders/"+id+"/documents/csv")).andReturn().getResponse().getContentAsByteArray();
        // Renaming alone, changing the address alone, and changing the supplier email independently
        // all invalidate the original confirmation, without touching the old order.
        mvc.perform(put("/api/locations/"+local).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Renamed venue\",\"address\":\"1 Example Street\"}")).andExpect(status().isOk());
        mvc.perform(get("/api/purchase-orders/"+id)).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.destinationChangedReason").value(org.hamcrest.Matchers.containsString("local")));
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(status().isConflict());
        mvc.perform(put("/api/locations/"+local).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Example venue\",\"address\":\"2 Changed Street\"}")).andExpect(status().isOk());
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(status().isConflict());
        mvc.perform(put("/api/locations/"+local).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Example venue\",\"address\":\"1 Example Street\"}")).andExpect(status().isOk());
        mvc.perform(put("/api/suppliers/"+a).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Stale destination A\",\"email\":\"new@example.invalid\"}")).andExpect(status().isOk());
        mvc.perform(get("/api/purchase-orders/"+id)).andExpect(jsonPath("$.destinationChangedReason").value(org.hamcrest.Matchers.containsString("email")));
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(status().isConflict());
        verify(mail,never()).availabilityReason();
        verify(mail,never()).send(any(),anyString(),any(),any());
        // Retrying creation with the same UUID must not update a snapshot, even after the supplier changed.
        assertEquals(id,create(input).path("id").asText());
        mvc.perform(put("/api/locations/"+local).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Renamed venue\",\"address\":\"2 Changed Street\"}")).andExpect(status().isOk());
        var duplicate=input.deepCopy().put("requestId",UUID.randomUUID().toString());
        var fresh=create(duplicate);
        assertNotEquals(id,fresh.path("id").asText());assertNotEquals(old.path("order").path("number").asText(),fresh.path("order").path("number").asText());
        assertEquals("new@example.invalid",fresh.path("order").path("recipient").asText());
        assertEquals("Renamed venue",fresh.path("order").path("customerName").asText());
        assertEquals("2 Changed Street",fresh.path("order").path("deliveryAddress").asText());
        assertTrue(fresh.path("destinationChangedReason").isNull());
        verify(mail,never()).send(any(),anyString(),any(),any());
        String receipt=UUID.randomUUID().toString();
        when(mail.send(any(),anyString(),any(),any())).thenReturn(receipt);
        mvc.perform(post("/api/purchase-orders/"+fresh.path("id").asText()+"/send").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"confirmed\":true,\"expectedRecipient\":\"new@example.invalid\"}")).andExpect(jsonPath("$.status").value("SENT"))
            .andExpect(jsonPath("$.providerMessageId").value(receipt)).andExpect(jsonPath("$.deliveryStatus").value("ACCEPTED"));
        verify(mail,times(1)).send(any(),anyString(),any(),any());
        mvc.perform(get("/api/purchase-orders/"+id)).andExpect(jsonPath("$.status").value("DRAFT"))
            .andExpect(jsonPath("$.order.recipient").value("supplier@example.invalid"))
            .andExpect(jsonPath("$.order.deliveryAddress").value("1 Example Street"))
            .andExpect(jsonPath("$.sendStartedAt").isEmpty());
        assertArrayEquals(pdf,mvc.perform(get("/api/purchase-orders/"+id+"/documents/pdf")).andReturn().getResponse().getContentAsByteArray());
        assertArrayEquals(csv,mvc.perform(get("/api/purchase-orders/"+id+"/documents/csv")).andReturn().getResponse().getContentAsByteArray());
    }
    @Test void destinationEditedDuringMailPreflightCannotClaimSend()throws Exception{
        long a=supplier("Race destination A").path("id").asLong(),b=supplier("Race destination B").path("id").asLong();
        long product=product(a,b,"PO-STALE-RACE");var input=request(a,product);
        line(input,product,"001-A","1","1");String id=create(input).path("id").asText();
        doAnswer(invocation->{
            mvc.perform(put("/api/locations/"+input.path("locationId").asLong()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Example venue\",\"address\":\"Race updated address\"}")).andExpect(status().isOk());
            return null;
        }).when(mail).availabilityReason();
        mvc.perform(post("/api/purchase-orders/"+id+"/send").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"confirmed\":true,\"expectedRecipient\":\"supplier@example.invalid\"}")).andExpect(status().isConflict());
        verify(mail,times(1)).availabilityReason();
        verify(mail,never()).send(any(),anyString(),any(),any());
        mvc.perform(get("/api/purchase-orders/"+id)).andExpect(jsonPath("$.status").value("DRAFT"))
            .andExpect(jsonPath("$.sendStartedAt").isEmpty()).andExpect(jsonPath("$.destinationChangedReason").isNotEmpty());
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

    @Test void receiptPersistsAndDeliveryLookupNeverResends()throws Exception{
        long a=supplier("Delivery supplier A").get("id").asLong(),b=supplier("Delivery supplier B").get("id").asLong();
        long product=product(a,b,"PO-DELIVERY");var input=request(a,product);line(input,product,"001-A","1","2");
        String id=create(input).get("id").asText(),receipt=UUID.randomUUID().toString();
        String endpoint="/api/purchase-orders/"+id, confirm="{\"confirmed\":true,\"expectedRecipient\":\"supplier@example.invalid\"}";
        when(mail.send(any(),anyString(),any(),any())).thenReturn(receipt);
        mvc.perform(post(endpoint+"/send").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm))
            .andExpect(jsonPath("$.deliveryStatus").value("ACCEPTED")).andExpect(jsonPath("$.providerMessageId").value(receipt));
        mvc.perform(get(endpoint)).andExpect(jsonPath("$.providerMessageId").value(receipt));
        mvc.perform(post(endpoint+"/delivery-status").with(user("ordinary").roles("USER")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mvc.perform(post(endpoint+"/delivery-status").with(csrf()).header("X-BarStock-Workspace","demo").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        var base=calendar.now();doReturn(base).when(calendar).now();
        when(mail.lookup(eq(receipt),any())).thenReturn(com.barstock.model.PurchaseOrder.DeliveryStatus.DELIVERED);
        mvc.perform(post(endpoint+"/delivery-status").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.deliveryStatus").value("DELIVERED"));
        mvc.perform(post(endpoint+"/delivery-status").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isTooManyRequests());
        doReturn(base.plusSeconds(61)).when(calendar).now();
        when(mail.lookup(eq(receipt),any())).thenThrow(new OrderMail.LookupFailure("lookup_unavailable"));
        mvc.perform(post(endpoint+"/delivery-status").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(jsonPath("$.deliveryStatus").value("DELIVERED")).andExpect(jsonPath("$.deliveryErrorCode").value("lookup_unavailable"));
        doReturn(base.plusSeconds(122)).when(calendar).now();
        doReturn(com.barstock.model.PurchaseOrder.DeliveryStatus.BOUNCED).when(mail).lookup(eq(receipt),any());
        mvc.perform(post(endpoint+"/delivery-status").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(jsonPath("$.deliveryStatus").value("BOUNCED"));
        mvc.perform(post(endpoint+"/send").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(jsonPath("$.status").value("SENT"));
        verify(mail,times(1)).send(any(),anyString(),any(),any());
    }

    @Test void uncertainDispatchRequiresVerifiedReceipt()throws Exception{
        long a=supplier("Reconcile supplier A").get("id").asLong(),b=supplier("Reconcile supplier B").get("id").asLong();
        long product=product(a,b,"PO-RECONCILE");var input=request(a,product);line(input,product,"001-A","1","2");
        String id=create(input).get("id").asText(),receipt=UUID.randomUUID().toString(),unknown=UUID.randomUUID().toString();
        String endpoint="/api/purchase-orders/"+id,confirm="{\"confirmed\":true,\"expectedRecipient\":\"supplier@example.invalid\"}";
        when(mail.send(any(),anyString(),any(),any())).thenThrow(new OrderMail.SendFailure("provider_uncertain",false));
        mvc.perform(post(endpoint+"/send").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(jsonPath("$.status").value("UNCERTAIN"));
        var base=calendar.now();doReturn(base).when(calendar).now();
        when(mail.lookup(eq(unknown),any())).thenThrow(new OrderMail.LookupFailure("receipt_unverified"));
        mvc.perform(post(endpoint+"/delivery-status").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.createObjectNode().put("messageId",unknown).toString()))
            .andExpect(jsonPath("$.status").value("UNCERTAIN")).andExpect(jsonPath("$.providerMessageId").doesNotExist());
        doReturn(base.plusSeconds(61)).when(calendar).now();
        when(mail.lookup(eq(receipt),any())).thenReturn(com.barstock.model.PurchaseOrder.DeliveryStatus.DELIVERED);
        mvc.perform(post(endpoint+"/delivery-status").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.createObjectNode().put("messageId",receipt).toString()))
            .andExpect(jsonPath("$.status").value("SENT")).andExpect(jsonPath("$.providerMessageId").value(receipt))
            .andExpect(jsonPath("$.deliveryReconciledBy").value("orders-test@example.invalid"));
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
            return UUID.randomUUID().toString();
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
        when(mail.send(any(),anyString(),any(),any())).thenThrow(new OrderMail.SendFailure("busy",true)).thenReturn(UUID.randomUUID().toString());
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm))
            .andExpect(jsonPath("$.status").value("DRAFT")).andExpect(jsonPath("$.sendErrorCode").value("busy"));
        mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm))
            .andExpect(jsonPath("$.status").value("SENT"));
        verify(mail,times(2)).send(any(),anyString(),any(),any());
    }

    @Test void twoLocationsHaveIndependentSequencesAndAccessIsAdminOnly()throws Exception{
        long a=supplier("Location supplier A").path("id").asLong(),b=supplier("Location supplier B").path("id").asLong();
        long product=product(a,b,"PO-LOCATIONS");
        var first=request(a,product);line(first,product,"001-A","1","2");
        long locationId=first.path("locationId").asLong();
        var second=request(b,product).put("locationId",locationId);line(second,product,"OTHER","1","2");
        var other=request(a,product);line(other,product,"001-A","1","2");
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var f1=pool.submit(()->create(first).path("order").path("number").asText());
            var f2=pool.submit(()->create(second).path("order").path("number").asText());
            String n1=f1.get(15,java.util.concurrent.TimeUnit.SECONDS),n2=f2.get(15,java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(n1.substring(2,6),n2.substring(2,6));
            assertEquals(java.util.Set.of("000001","000002"),java.util.Set.of(n1.substring(6,12),n2.substring(6,12)));
            String n3=create(other).path("order").path("number").asText();
            assertNotEquals(n1.substring(2,6),n3.substring(2,6));assertEquals("000001",n3.substring(6,12));
        } finally {pool.shutdownNow();}
        mvc.perform(get("/api/locations").with(user("ordinary").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/locations").with(user("ordinary").roles("USER")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"X\",\"address\":\"Y\"}")).andExpect(status().isForbidden());
    }
    @Test void expiredDraftAtDublinMidnightCannotSendAndFreshDraftKeepsOriginalDocuments()throws Exception{
        doReturn(java.time.Instant.parse("2026-12-29T23:59:44Z")).when(calendar).now();
        mvc.perform(get("/api/purchase-orders/business-date"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.today").value("2026-12-29")).andExpect(jsonPath("$.millisecondsUntilNextDay").value(16000));
        long a=supplier("Midnight supplier A").get("id").asLong(),b=supplier("Midnight supplier B").get("id").asLong();
        long product=product(a,b,"PO-MIDNIGHT");var input=request(a,product).put("deliveryDate","2026-12-29");
        line(input,product,"001-A","2","10");var old=create(input);String id=old.path("id").asText();
        byte[] oldPdf=mvc.perform(get("/api/purchase-orders/"+id+"/documents/pdf")).andReturn().getResponse().getContentAsByteArray();
        doReturn(java.time.Instant.parse("2026-12-30T00:00:04Z")).when(calendar).now();
        mvc.perform(get("/api/purchase-orders/business-date"))
            .andExpect(jsonPath("$.today").value("2026-12-30")).andExpect(jsonPath("$.millisecondsUntilNextDay").value(86396000));
        mvc.perform(post("/api/purchase-orders/"+id+"/send").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"confirmed\":true,\"expectedRecipient\":\"supplier@example.invalid\"}")).andExpect(status().isBadRequest());
        verify(mail,never()).send(any(),anyString(),any(),any());
        var duplicate=input.deepCopy().put("requestId",UUID.randomUUID().toString()).put("deliveryDate","2026-12-30");
        var next=create(duplicate);assertNotEquals(id,next.path("id").asText());assertNotEquals(old.path("order").path("number").asText(),next.path("order").path("number").asText());
        assertEquals("DRAFT",next.path("status").asText());assertEquals("2026-12-30",next.path("order").path("deliveryDate").asText());
        mvc.perform(get("/api/purchase-orders/"+id)).andExpect(jsonPath("$.status").value("DRAFT"))
            .andExpect(jsonPath("$.order.deliveryDate").value("2026-12-29"));
        assertArrayEquals(oldPdf,mvc.perform(get("/api/purchase-orders/"+id+"/documents/pdf")).andReturn().getResponse().getContentAsByteArray());
        verify(mail,never()).send(any(),anyString(),any(),any());
        mvc.perform(get("/api/purchase-orders/business-date").with(user("ordinary").roles("USER"))).andExpect(status().isForbidden());
    }

    @Test void businessDateUsesActualDublinDstRollover()throws Exception{
        doReturn(java.time.Instant.parse("2026-03-29T00:00:00Z")).when(calendar).now();
        mvc.perform(get("/api/purchase-orders/business-date")).andExpect(jsonPath("$.today").value("2026-03-29"))
            .andExpect(jsonPath("$.millisecondsUntilNextDay").value(23*60*60*1000));
        doReturn(java.time.Instant.parse("2026-10-24T23:00:00Z")).when(calendar).now();
        mvc.perform(get("/api/purchase-orders/business-date")).andExpect(jsonPath("$.today").value("2026-10-25"))
            .andExpect(jsonPath("$.millisecondsUntilNextDay").value(25*60*60*1000));
    }

    @Test void demoNeverAllowsSmtpEvenWhenEnabled()throws Exception{
        mvc.perform(get("/api/purchase-orders/settings").header("X-BarStock-Workspace","demo")).andExpect(status().isOk())
            .andExpect(jsonPath("$.disabledReason").value("Área de prueba: nunca se envían correos a proveedores."));
        mvc.perform(get("/api/purchase-orders/settings").with(user("ordinary").roles("USER"))).andExpect(status().isForbidden());
        verifyNoInteractions(mail);
    }
}
