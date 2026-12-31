package com.barstock.telemetry;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import java.net.URI;
import java.net.http.*;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TelemetryHttpIntegrationTests.Enabled.class)
class TelemetryHttpIntegrationTests {
    private static final String TOKEN="synthetic-key-012345678901234567890";
    @LocalServerPort int port;
    @TestConfiguration static class Enabled {
        @Bean @Primary MyAdminTelemetry syntheticTelemetry(){
            return new MyAdminTelemetry(MyAdminTelemetry.Config.parse(Map.of("MYADMIN_TELEMETRY_ENABLED","true",
                "MYADMIN_TELEMETRY_READ_TOKEN",TOKEN,"MYADMIN_TELEMETRY_ENVIRONMENT","test")),System::nanoTime);
        }
    }
    private HttpResponse<String> get(String path,String token)throws Exception{
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path));
        if(token!=null)request.header("Authorization","Bearer "+token);
        return HttpClient.newHttpClient().send(request.GET().build(),HttpResponse.BodyHandlers.ofString());
    }
    @Test void actualHttpEntryPointReadsPoolGaugesAndDoesNotCountPolls()throws Exception{
        var json=new ObjectMapper();
        assertEquals(401,get("/internal/telemetry",null).statusCode());
        assertEquals(404,get("/internal/telemetry/email-service",TOKEN).statusCode());
        var first=get("/internal/telemetry",TOKEN);assertEquals(200,first.statusCode());
        var a=json.readTree(first.body());assertTrue(a.path("metrics").has("db_connections_active"));
        assertTrue(a.path("metrics").path("db_connections_max").asInt()>0);
        assertEquals("unknown",a.path("dependencies").path("db").asText());
        assertEquals(200,get("/api/health",null).statusCode());
        var b=json.readTree(get("/internal/telemetry",TOKEN).body());
        assertEquals(a.path("instance_id"),b.path("instance_id"));
        assertEquals(a.path("metrics").path("requests_total").asInt()+1,b.path("metrics").path("requests_total").asInt());
        assertEquals("GET /api/health",b.path("routes").get(0).path("route").asText());
        assertEquals(0,java.time.Instant.parse(b.path("captured_at").asText()).getNano()%1_000_000);
    }
}
