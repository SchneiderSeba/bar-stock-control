package com.barstock.managersnotes.mail;

import com.barstock.orders.OrderMail;
import com.barstock.model.PurchaseOrder.DeliveryStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class ManagersReportMailHttpTests {
    @Test void separateExplicitEnableAndPrivateSyntheticHttpContract()throws Exception{
        String token="synthetic-report-token-for-local-test",receipt="12345678-7000-4000-8000-000000000001";
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var modern=new AtomicBoolean();
        var sends=new AtomicInteger();var body=new AtomicReference<String>();var lookup=new AtomicReference<String>();var auth=new AtomicReference<String>();
        server.createContext("/report-status",exchange->{byte[] payload=(modern.get()?"{\"code\":\"ready\",\"reportTemplate\":3}":"{\"code\":\"ready\"}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,payload.length);try(var out=exchange.getResponseBody()){out.write(payload);}});
        server.createContext("/send-managers-report",exchange->{
            sends.incrementAndGet();auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            body.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            byte[] payload=("{\"code\":\"accepted\",\"attempted\":true,\"messageId\":\""+receipt+"\"}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,payload.length);try(var out=exchange.getResponseBody()){out.write(payload);}
        });
        server.createContext("/send-managers-report-v3",exchange->{
            if(!modern.get()){
                byte[] rejection="{\"code\":\"not_found\",\"attempted\":false}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(404,rejection.length);try(var out=exchange.getResponseBody()){out.write(rejection);}
                return;
            }
            sends.incrementAndGet();body.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            byte[] payload=("{\"code\":\"accepted\",\"attempted\":true,\"messageId\":\""+receipt+"\"}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,payload.length);try(var out=exchange.getResponseBody()){out.write(payload);}
        });
        server.createContext("/delivery-status",exchange->{
            lookup.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            byte[] payload=("{\"code\":\"verified\",\"deliveryStatus\":\"DELIVERED\",\"messageId\":\""+receipt+"\"}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,payload.length);try(var out=exchange.getResponseBody()){out.write(payload);}
        });
        server.start();var json=new ObjectMapper();
        var client=new OrderMail(false,"http://127.0.0.1:"+server.getAddress().getPort(),token,"",json);
        var day=LocalDate.of(2026,12,30);String ref="12345678-6000-4000-8000-000000000001";
        var pdf="%PDF-1.7 synthetic".getBytes(StandardCharsets.UTF_8);
        try{
            assertNotNull(client.reportDisabledReason());
            var blocked=assertThrows(OrderMail.SendFailure.class,()->client.sendManagersReport(ref,"doc@example.invalid","Synthetic",day,pdf));
            assertTrue(blocked.notAttempted());assertEquals(0,sends.get());
            ReflectionTestUtils.setField(client,"reportEnabled",true);
            assertNull(client.reportAvailabilityReason());assertNotNull(client.disabledReason());
            assertEquals(receipt,client.sendManagersReport(ref,"doc@example.invalid","Synthetic",day,pdf));
            var request=json.readTree(body.get());assertEquals("Bearer "+token,auth.get());
            assertEquals(ref,request.path("reference").asText());assertEquals("doc@example.invalid",request.path("recipient").asText());
            assertEquals("Synthetic",request.path("location").asText());assertEquals(day.toString(),request.path("date").asText());
            assertArrayEquals(pdf,Base64.getDecoder().decode(request.path("pdf").asText()));
            assertFalse(request.has("html"));assertFalse(request.has("subject"));assertFalse(request.has("csv"));
            assertNotNull(client.reportAvailabilityReasonV3());
            var oldRoute=assertThrows(OrderMail.SendFailure.class,()->client.sendManagersReportV3(ref,"doc@example.invalid","Synthetic",day,pdf,java.util.Map.of("state","FINALIZED")));
            assertTrue(oldRoute.notAttempted());assertEquals(1,sends.get());
            modern.set(true);assertNull(client.reportAvailabilityReasonV3());
            assertEquals(receipt,client.sendManagersReportV3(ref,"doc@example.invalid","Synthetic",day,pdf,java.util.Map.of("state","FINALIZED")));
            var v3=json.readTree(body.get());assertEquals("FINALIZED",v3.path("report").path("state").asText());
            assertFalse(v3.has("html"));assertArrayEquals(pdf,Base64.getDecoder().decode(v3.path("pdf").asText()));

            String subject=ManagersNoteDocuments.subject("Synthetic",day,ref);
            assertEquals(DeliveryStatus.DELIVERED,client.lookupManagersReport(receipt,"doc@example.invalid",subject));
            var checked=json.readTree(lookup.get());assertEquals(receipt,checked.path("messageId").asText());assertEquals(subject,checked.path("subject").asText());
        }finally{server.stop(0);}
        assertNotNull(client.reportAvailabilityReason());
    }
}
