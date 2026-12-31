package com.barstock.telemetry;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class EmailTelemetryRelayTests {
    static final String TOKEN="synthetic-email-key-0123456789012345";
    final ObjectMapper json=new ObjectMapper();
    Map<String,String> env(String uri){return Map.of("MYADMIN_TELEMETRY_ENABLED","true","MYADMIN_TELEMETRY_EMAIL_RELAY_TOKEN",TOKEN,
        "MYADMIN_TELEMETRY_READ_TOKEN","synthetic-other-backend-key-01234567","BARSTOCK_PO_MAIL_URL",uri);}
    @Test void onlyFixedPrivateRailwayOriginAndSeparateToken(){
        assertNotNull(EmailTelemetryRelay.Config.parse(env("http://email-service.railway.internal:8080")));
        for(String url:List.of("https://public.invalid","http://127.0.0.1:8080","http://email-service.railway.internal/send",
            "http://email-service.railway.internal?secret=1","http://user:pass@email-service.railway.internal",
            "http://email-service.railway.internal.public.invalid"))assertNull(EmailTelemetryRelay.Config.parse(env(url)));
        var same=new HashMap<>(env("http://email-service.railway.internal"));same.put("MYADMIN_TELEMETRY_READ_TOKEN",TOKEN);
        assertNull(EmailTelemetryRelay.Config.parse(same));
        same=new HashMap<>(env("http://email-service.railway.internal"));same.put("BARSTOCK_PO_MAIL_TOKEN",TOKEN);
        assertNull(EmailTelemetryRelay.Config.parse(same));
    }
    private MockHttpServletResponse pull(EmailTelemetryRelay relay,String method,String auth,String query)throws Exception{
        var req=new MockHttpServletRequest(method,"/internal/telemetry/email-service");req.setQueryString(query);
        if(auth!=null)req.addHeader("Authorization",auth);
        var res=new MockHttpServletResponse();
        new TelemetryReadFilter(new MyAdminTelemetry(null,System::nanoTime),json,relay).doFilter(req,res,(r,s)->fail("Never fall through"));
        return res;
    }
    @Test void syntheticReceiverUsesFixedGetAndValidatesAndBoundsResponse()throws Exception{
        var valid=json.readTree("""
            {"schema_version":1,"batch_id":"00000000-0000-4000-8000-000000000001","instance_id":"00000000-0000-4000-8000-000000000002",
            "counter_mode":"cumulative","captured_at":"2026-12-30T00:00:00Z","application":"barstock","service":"email-service",
            "environment":"test","version":"unknown","commit":"unknown","interval_seconds":60,
            "metrics":{"requests_total":0,"errors_total":0,"requests_4xx":0,"requests_5xx":0,"uptime_seconds":1,"memory_bytes":100,"email_accepted":0,"email_failed":0},
            "dependencies":{"resend":"unknown"},"routes":[]}
            """);
        var mode=new AtomicInteger();var calls=new AtomicInteger();var forwardedToken=new AtomicReference<String>();
        HttpServer server=HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(),0),0);
        server.createContext("/internal/telemetry",ex->{try{
            calls.incrementAndGet();forwardedToken.set(ex.getRequestHeaders().getFirst("Authorization"));
            assertEquals("GET",ex.getRequestMethod());assertNull(ex.getRequestURI().getQuery());
            if(mode.get()==3){ex.getResponseHeaders().set("Location","/send");ex.sendResponseHeaders(302,-1);return;}
            if(mode.get()==4){ex.sendResponseHeaders(200,0);ex.getResponseBody().write(123);ex.getResponseBody().flush();try{Thread.sleep(4500);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}return;}
            var output=mode.get()==1?valid.deepCopy().toString().replace("\"routes\":[]","\"routes\":[],\"private\":\"customer@example.invalid\""):
                mode.get()==2?"x".repeat(17000):valid.toString();
            byte[] data=output.getBytes(java.nio.charset.StandardCharsets.UTF_8);ex.sendResponseHeaders(200,data.length);ex.getResponseBody().write(data);
        }finally{ex.close();}});
        server.createContext("/send",ex->{calls.addAndGet(100);ex.sendResponseHeaders(500,-1);ex.close();});
        server.start();
        // Package-private construction permits loopback only for this test; parser rejects it.
        var cfg=new EmailTelemetryRelay.Config(URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/internal/telemetry"),TOKEN);
        try{
            var relay=new EmailTelemetryRelay(cfg,json);
            assertEquals(401,pull(relay,"GET","Bearer wrong",null).getStatus());
            assertEquals(404,pull(relay,"POST","Bearer "+TOKEN,null).getStatus());
            assertEquals(404,pull(relay,"GET","Bearer "+TOKEN,"url=somewhere").getStatus());
            assertEquals(0,calls.get());
            var ok=pull(relay,"GET","Bearer "+TOKEN,null);assertEquals(200,ok.getStatus());assertEquals(valid,json.readTree(ok.getContentAsByteArray()));
            assertEquals("Bearer "+TOKEN,forwardedToken.get());assertTrue(ok.getHeader("Cache-Control").contains("no-store"));
            for(int m=1;m<=3;m++){mode.set(m);var res=pull(relay,"GET","Bearer "+TOKEN,null);assertEquals(503,res.getStatus());assertEquals(0,res.getContentAsByteArray().length);}
            assertEquals(4,calls.get());
            mode.set(4);long start=System.nanoTime();assertEquals(503,pull(relay,"GET","Bearer "+TOKEN,null).getStatus());
            assertTrue(System.nanoTime()-start<4_000_000_000L,"Body wait must be bounded by total deadline");
        }finally{server.stop(0);}
    }
}
