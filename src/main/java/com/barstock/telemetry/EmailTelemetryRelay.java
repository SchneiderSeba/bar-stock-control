package com.barstock.telemetry;

import com.fasterxml.jackson.databind.*;
import org.springframework.stereotype.Component;
import java.net.*;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.Flow;
import java.io.ByteArrayOutputStream;

/** Private, fixed-target read relay. No public email-service domain, send calls or request-controlled URL. */
@Component
public final class EmailTelemetryRelay {
    private static final int MAX=16*1024;
    private static final Set<String> METRICS=Set.of("requests_total","errors_total","requests_4xx","requests_5xx",
        "latency_p50_ms","latency_p95_ms","latency_p99_ms","uptime_seconds","memory_bytes","email_accepted","email_failed");
    private static final Set<String> ROUTES=Set.of("GET /health","GET /status","POST /send","POST /delivery-status");
    private static final Set<String> FIELDS=Set.of("schema_version","batch_id","instance_id","counter_mode","captured_at",
        "application","service","environment","version","commit","interval_seconds","metrics","dependencies","routes");
    record Config(URI endpoint,String token) {
        static Config parse(Map<String,String> env){
            try{
                if(!"true".equals(env.get("MYADMIN_TELEMETRY_ENABLED")))return null;
                String token=env.getOrDefault("MYADMIN_TELEMETRY_EMAIL_RELAY_TOKEN","");
                if(!token.matches("[A-Za-z0-9_-]{32,256}")||token.equals(env.get("MYADMIN_TELEMETRY_READ_TOKEN"))||token.equals(env.get("BARSTOCK_PO_MAIL_TOKEN")))return null;
                var origin=URI.create(env.getOrDefault("BARSTOCK_PO_MAIL_URL",""));
                if(!Set.of("http","https").contains(origin.getScheme())||origin.getHost()==null||
                    !origin.getHost().matches("[A-Za-z0-9-]+\\.railway\\.internal")||origin.getRawUserInfo()!=null||
                    origin.getRawQuery()!=null||origin.getRawFragment()!=null||!Set.of("","/").contains(origin.getRawPath()))return null;
                return new Config(origin.resolve("/internal/telemetry"),token);
            }catch(RuntimeException ignored){return null;}
        }
    }
    private final Config config;private final ObjectMapper json;private final HttpClient client;
    private final Semaphore slots=new Semaphore(2);
    @org.springframework.beans.factory.annotation.Autowired
    public EmailTelemetryRelay(ObjectMapper json){this(Config.parse(System.getenv()),json);}
    EmailTelemetryRelay(Config config,ObjectMapper json){
        this.config=config;this.json=json;
        client=config==null?null:HttpClient.newBuilder().connectTimeout(Duration.ofMillis(1200))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    }
    public boolean enabled(){return config!=null;}
    boolean authorized(String actual){
        if(!enabled()||actual==null||actual.length()>263)return false;
        try{
            var hash=MessageDigest.getInstance("SHA-256");
            return MessageDigest.isEqual(hash.digest(("Bearer "+config.token).getBytes(StandardCharsets.UTF_8)),hash.digest(actual.getBytes(StandardCharsets.UTF_8)));
        }catch(NoSuchAlgorithmException e){return false;}
    }
    JsonNode read(){
        if(!enabled()||!slots.tryAcquire())return null;
        CompletableFuture<HttpResponse<byte[]>> request=null;
        try{
            var req=HttpRequest.newBuilder(config.endpoint).timeout(Duration.ofSeconds(3)).GET()
                .header("Authorization","Bearer "+config.token).header("Accept","application/json").build();
            request=client.sendAsync(req,info->new LimitedBody());
            var response=request.get(3,TimeUnit.SECONDS);
            if(response.statusCode()!=200)return null;
            var content=json.readTree(response.body());
            // Strict schema allows only known bounded scalar types and safe route templates.
            return valid(content)?content:null;
        }catch(InterruptedException ex){Thread.currentThread().interrupt();return null;}
        catch(Exception ignored){return null;}
        finally{if(request!=null&&!request.isDone())request.cancel(true);slots.release();}
    }
    private static Set<String> fields(JsonNode node){
        var result=new HashSet<String>();if(node!=null&&node.isObject())node.fieldNames().forEachRemaining(result::add);return result;
    }
    private static boolean string(JsonNode n,String pattern){return n.isTextual()&&n.asText().matches(pattern);}
    private static boolean uuid(JsonNode n){return string(n,"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");}
    private static boolean numeric(JsonNode n){return n.isNumber()&&Double.isFinite(n.asDouble())&&n.asDouble()>=0&&n.asDouble()<=9_007_199_254_740_991L;}
    static boolean valid(JsonNode n){
        if(n==null||!fields(n).equals(FIELDS)||!n.path("schema_version").isIntegralNumber()||n.path("schema_version").asInt()!=1||
            !"barstock".equals(n.path("application").asText())||!"email-service".equals(n.path("service").asText())||
            !"cumulative".equals(n.path("counter_mode").asText())||!uuid(n.path("batch_id"))||!uuid(n.path("instance_id"))||
            !string(n.path("environment"),"production|test|development")||
            !string(n.path("version"),"[A-Za-z0-9][A-Za-z0-9._+-]{0,63}")||!string(n.path("commit"),"unknown|[0-9a-f]{7,64}")||
            !n.path("interval_seconds").isIntegralNumber()||n.path("interval_seconds").asInt()<30||n.path("interval_seconds").asInt()>3600)return false;
        try{if(!n.path("captured_at").isTextual()||n.path("captured_at").asText().length()>40)return false;Instant.parse(n.path("captured_at").asText());}
        catch(Exception ex){return false;}
        var m=n.path("metrics");if(!m.isObject()||!METRICS.containsAll(fields(m))||
            !fields(m).containsAll(Set.of("requests_total","errors_total","requests_4xx","requests_5xx","uptime_seconds","memory_bytes","email_accepted","email_failed")))return false;
        for(var value:m)if(!numeric(value))return false;
        var deps=n.path("dependencies");if(!fields(deps).equals(Set.of("resend"))||!string(deps.path("resend"),"up|down|unknown"))return false;
        var routes=n.path("routes");if(!routes.isArray()||routes.size()>ROUTES.size())return false;
        var seen=new HashSet<String>();
        for(var route:routes){
            String name=route.path("route").asText();
            if(!fields(route).equals(Set.of("route","requests","errors","p50_ms","p95_ms","p99_ms"))||
                !ROUTES.contains(name)||!seen.add(name))return false;
            for(String key:List.of("requests","errors","p50_ms","p95_ms","p99_ms"))if(!numeric(route.path(key)))return false;
        }
        return true;
    }
    // Completion includes the entire bounded response body, not merely headers.
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        final CompletableFuture<byte[]> result=new CompletableFuture<>();final ByteArrayOutputStream data=new ByteArrayOutputStream();
        Flow.Subscription subscription;
        public CompletionStage<byte[]> getBody(){return result;}
        public void onSubscribe(Flow.Subscription s){subscription=s;s.request(1);}
        public void onNext(List<ByteBuffer> buffers){
            for(var buffer:buffers){
                if(buffer.remaining()>MAX-data.size()){subscription.cancel();result.completeExceptionally(new IllegalArgumentException("Size limit"));return;}
                byte[] bytes=new byte[buffer.remaining()];buffer.get(bytes);data.writeBytes(bytes);
            }
            subscription.request(1);
        }
        public void onError(Throwable error){result.completeExceptionally(error);}
        public void onComplete(){result.complete(data.toByteArray());}
    }
}
