package com.barstock.orders;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class OrderMailMimeTests {
    private final String token="synthetic-internal-token-not-a-real-secret";
    private final ObjectMapper json=new ObjectMapper();
    @Test void boundedPrivateHttpContractAndUnavailableService() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var status=new AtomicInteger(200);var body=new AtomicReference<>("");
        var request=new AtomicReference<String>();var authorization=new AtomicReference<String>();
        server.createContext("/status",e->{
            var payload=(status.get()==200?"{\"code\":\"ready\"}":"{\"code\":\"not_configured\"}").getBytes(StandardCharsets.UTF_8);
            e.sendResponseHeaders(status.get(),payload.length);try(var out=e.getResponseBody()){out.write(payload);}
        });
        var resultStatus=new AtomicInteger(200);
        body.set("{\"code\":\"accepted\",\"attempted\":true,\"messageId\":\"12345678-0000-4000-8000-000000000001\"}");
        server.createContext("/send",e->{
            authorization.set(e.getRequestHeaders().getFirst("Authorization"));
            request.set(new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            var payload=body.get().getBytes(StandardCharsets.UTF_8);e.sendResponseHeaders(resultStatus.get(),payload.length);
            try(var out=e.getResponseBody()){out.write(payload);}
        });
        server.start();
        var mail=new OrderMail(true,"http://127.0.0.1:"+server.getAddress().getPort(),token,"sender@example.invalid",json);
        byte[] csv="index,product_code\r\n0,SYNTHETIC\r\n".getBytes(StandardCharsets.UTF_8);
        byte[] pdf="%PDF-1.7 synthetic".getBytes(StandardCharsets.UTF_8);
        var snapshot=new PurchaseOrders.Snapshot("BS-00000000-0000-4000-8000-000000000001",1L,"Synthetic supplier","supplier@example.invalid",
            LocalDate.of(2027,1,1),"Example venue","42","1 Example Street","1234","venue@example.invalid","test",List.of(),BigDecimal.ZERO,null);
        try {
            assertNull(mail.availabilityReason());assertEquals("sender@example.invalid",mail.defaultReplyTo());
            assertEquals("12345678-0000-4000-8000-000000000001",mail.send(snapshot,"<p>Order details</p>",csv,pdf));
            var received=json.readTree(request.get());
            assertEquals("Bearer "+token,authorization.get());assertEquals(snapshot.recipient(),received.get("recipient").asText());
            assertEquals(snapshot.replyTo(),received.get("replyTo").asText());
            assertArrayEquals(csv,Base64.getDecoder().decode(received.get("csv").asText()));assertArrayEquals(pdf,Base64.getDecoder().decode(received.get("pdf").asText()));
            status.set(503);assertTrue(mail.availabilityReason().contains("Resend"));
            resultStatus.set(503);body.set("{\"code\":\"busy\",\"attempted\":false}");
            var safe=assertThrows(OrderMail.SendFailure.class,()->mail.send(snapshot,"<p>Order details</p>",csv,pdf));
            assertTrue(safe.notAttempted());assertEquals("busy",safe.code());
            resultStatus.set(502);body.set("{\"code\":\"provider_uncertain\",\"attempted\":true}");
            var uncertain=assertThrows(OrderMail.SendFailure.class,()->mail.send(snapshot,"<p>Order details</p>",csv,pdf));
            assertFalse(uncertain.notAttempted());assertEquals("provider_uncertain",uncertain.code());
        } finally {server.stop(0);}
        assertNotNull(mail.availabilityReason());
        var lost=assertThrows(OrderMail.SendFailure.class,()->mail.send(snapshot,"<p>Order details</p>",csv,pdf));
        assertFalse(lost.notAttempted());
    }
}
