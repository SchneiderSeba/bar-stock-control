package com.barstock.telemetry;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class MyAdminTelemetryTests {
    private static final String TOKEN="synthetic-key-012345678901234567890";
    private final ObjectMapper json=new ObjectMapper();
    private Map<String,String> env(){return Map.of("MYADMIN_TELEMETRY_ENABLED","true","MYADMIN_TELEMETRY_READ_TOKEN",TOKEN);}
    @Test void onlyExplicitValidConfiguration(){
        assertNull(MyAdminTelemetry.Config.parse(Map.of()));
        var changed=new HashMap<>(env());changed.put("MYADMIN_TELEMETRY_READ_TOKEN","short");assertNull(MyAdminTelemetry.Config.parse(changed));
        changed=new HashMap<>(env());changed.put("BARSTOCK_PO_MAIL_TOKEN",TOKEN);assertNull(MyAdminTelemetry.Config.parse(changed));
        var valid=MyAdminTelemetry.Config.parse(env());assertNotNull(valid);assertEquals(60,valid.interval());assertEquals("unknown",valid.commit());
        changed=new HashMap<>(env());changed.put("MYADMIN_TELEMETRY_LATENCY_WINDOW_SECONDS","300");
        assertEquals(300,MyAdminTelemetry.Config.parse(changed).interval());
        changed.put("MYADMIN_TELEMETRY_LATENCY_WINDOW_SECONDS","5");assertNull(MyAdminTelemetry.Config.parse(changed));
    }
    private MockHttpServletResponse request(MyAdminTelemetry telemetry,String method,String auth,String query)throws Exception{
        var req=new MockHttpServletRequest(method,"/internal/telemetry");req.setQueryString(query);
        if(auth!=null)req.addHeader("Authorization",auth);
        var res=new MockHttpServletResponse();
        new TelemetryReadFilter(telemetry,json,new EmailTelemetryRelay(null,json)).doFilter(req,res,(r,s)->fail("Never fall through to business routes"));
        assertTrue(res.getHeader("Cache-Control").contains("no-store"));return res;
    }
    @Test void exactReadEndpointIsDisabledByDefaultAndIndependentlyAuthenticated()throws Exception{
        var off=new MyAdminTelemetry(null,System::nanoTime);
        assertEquals(404,request(off,"GET","Bearer "+TOKEN,null).getStatus());
        var on=new MyAdminTelemetry(MyAdminTelemetry.Config.parse(env()),System::nanoTime);
        assertEquals(401,request(on,"GET",null,null).getStatus());
        assertEquals(401,request(on,"GET","Bearer another-token",null).getStatus());
        assertEquals(404,request(on,"POST","Bearer "+TOKEN,null).getStatus());
        assertEquals(404,request(on,"GET","Bearer "+TOKEN,"token=private").getStatus());
        assertEquals(200,request(on,"GET","Bearer "+TOKEN,null).getStatus());
    }
    @Test void repeatedPullsDoNotResetAndRollingLatencyExpiresWithoutMutatingCounters()throws Exception{
        var time=new AtomicLong(100_000_000_000L);
        var telemetry=new MyAdminTelemetry(MyAdminTelemetry.Config.parse(env()),time::get);
        telemetry.request("GET /api/purchase-orders/{id}",200,9_000_000);
        telemetry.request("GET /api/private/customer@example.invalid",503,500_000_000);
        telemetry.event("orders_created");telemetry.event("secret-tenant");telemetry.emailService("up");
        var first=json.readTree(request(telemetry,"GET","Bearer "+TOKEN,null).getContentAsByteArray());
        var second=json.readTree(request(telemetry,"GET","Bearer "+TOKEN,null).getContentAsByteArray());
        assertEquals(first.path("instance_id"),second.path("instance_id"));assertNotEquals(first.path("batch_id"),second.path("batch_id"));
        assertEquals("cumulative",second.path("counter_mode").asText());
        assertTrue(second.path("captured_at").asText().matches(".*(?:\\.\\d{3})?Z"));
        assertEquals(2,second.path("metrics").path("requests_total").asInt());
        assertEquals(1,second.path("metrics").path("errors_total").asInt());
        assertEquals(1,second.path("metrics").path("orders_created").asInt());
        assertEquals(1,second.path("routes").size());assertFalse(second.toString().contains("customer@example.invalid"));
        assertFalse(second.toString().contains("secret-tenant"));assertFalse(second.toString().contains(TOKEN));
        assertEquals("up",second.path("dependencies").path("email_service").asText());
        time.addAndGet(80_000_000_000L);
        var later=json.readTree(request(telemetry,"GET","Bearer "+TOKEN,null).getContentAsByteArray());
        assertEquals(2,later.path("metrics").path("requests_total").asInt());
        assertFalse(later.path("metrics").has("latency_p95_ms"));assertEquals("unknown",later.path("dependencies").path("email_service").asText());
        assertEquals(0,later.path("routes").size());
        telemetry.request("GET /api/health",200,700_000_000_000L);
        var overflow=json.readTree(request(telemetry,"GET","Bearer "+TOKEN,null).getContentAsByteArray());
        assertEquals(3,overflow.path("metrics").path("requests_total").asInt());
        assertFalse(overflow.path("metrics").has("latency_p99_ms"));assertEquals(0,overflow.path("routes").size());
    }
}
