package com.barstock.managersnotes.toast;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.Flow;
import java.util.regex.Pattern;

import static com.barstock.managersnotes.toast.ToastSalesCalculator.*;

interface ToastSourceFactory {
    ToastSalesCalculator.Source open(String restaurantGuid, ToastSecretBox.Credentials credentials);
}

/** Fixed Toast origin; read-only business endpoints. No response bodies or credentials in exceptions. */
@Component
final class ToastHttpClient implements ToastSourceFactory {
    private static final String ORIGIN="https://ws-api.toasttab.com";
    private static final int BODY_LIMIT=8*1024*1024, RUN_LIMIT=64*1024*1024;
    private static final Pattern NEXT=Pattern.compile("rel\\s*=\\s*\"?next\"?",Pattern.CASE_INSENSITIVE);
    private final ObjectMapper json;
    private final String origin;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    @org.springframework.beans.factory.annotation.Autowired
    ToastHttpClient(ObjectMapper json) {this(json,ORIGIN);}
    // Package-private test seam; runtime origin is the constant above, never configuration or user input.
    ToastHttpClient(ObjectMapper json,String origin) {
        this.json=json.copy().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);this.origin=origin;
    }
    public Source open(String restaurantGuid,ToastSecretBox.Credentials credentials) {
        return new Session(guid(restaurantGuid),credentials);
    }

    private final class Session implements Source {
        private final long deadline=System.nanoTime()+Duration.ofSeconds(105).toNanos();
        private final String location;
        private String token;
        private int consumed;
        Session(String location,ToastSecretBox.Credentials credentials) {
            this.location=location;
            try {
                String body=json.writeValueAsString(Map.of("clientId",credentials.clientId(),
                        "clientSecret",credentials.clientSecret(),"userAccessType","TOAST_MACHINE_CLIENT"));
                JsonNode auth=request("/authentication/v1/authentication/login",body).body;
                token=auth.path("token").path("accessToken").asText("");
                if(token.isBlank()||token.length()>8192||token.chars().anyMatch(Character::isISOControl))
                    throw new Hold("Toast no entregó un token válido.");
            } catch(Hold e) { throw e; }
              catch(Exception e) { throw new Hold("No se pudo autenticar en Toast."); }
        }
        private record Response(JsonNode body,HttpHeaders headers) {}
        private Response request(String path,String login) {
            long remaining=deadline-System.nanoTime();
            if(remaining<=0)throw new Hold("Tiempo de lectura Toast agotado; reintentar.");
            long ms=Math.max(1,Math.min(TimeUnit.NANOSECONDS.toMillis(remaining),15000));
            HttpRequest.Builder b=HttpRequest.newBuilder(URI.create(origin+path)).timeout(Duration.ofMillis(ms))
                    .header("Accept","application/json");
            if(login!=null)b.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(login));
            else b.header("Authorization","Bearer "+token).header("Toast-Restaurant-External-ID",location).GET();
            CompletableFuture<HttpResponse<byte[]>> request=null;
            try {
                request=http.sendAsync(b.build(),info->new LimitedBody(BODY_LIMIT));
                HttpResponse<byte[]> r=request.get(ms,TimeUnit.MILLISECONDS);
                if(r.statusCode()!=200)throw new Hold(r.statusCode()==429
                        ?"Toast limitó las solicitudes; reintentar más tarde."
                        :"Toast HTTP "+r.statusCode()+"; no se publicaron ventas.");
                consumed=Math.addExact(consumed,r.body().length);
                if(consumed>RUN_LIMIT)throw new Hold("Lectura Toast demasiado extensa; revisar.");
                JsonNode body=json.readTree(r.body());
                if(body==null||body.isNull())throw new Hold("Respuesta Toast inválida.");
                return new Response(body,r.headers());
            } catch(Hold e){ throw e; }
              catch(InterruptedException e){Thread.currentThread().interrupt();throw new Hold("Lectura Toast interrumpida.");}
              catch(Exception e){throw new Hold("Error o tiempo de espera al leer Toast; reintentar.");}
            finally { if(request!=null&&!request.isDone())request.cancel(true); }
        }
        private Response get(String path){return request(path,null);}
        public List<JsonNode> categories() {
            List<JsonNode> all=new ArrayList<>();Set<String> seen=new HashSet<>();String next="";
            for(int i=0;i<100;i++){
                Response r=get("/config/v2/salesCategories"+(next.isEmpty()?"":"?pageToken="+URLEncoder.encode(next,StandardCharsets.UTF_8)));
                all.addAll(requireArray(r.body));
                if(all.size()>10000)throw new Hold("Demasiadas categorías Toast.");
                next=r.headers.firstValue("toast-next-page-token").orElse("");
                if(next.isEmpty())return all;
                if(next.length()>4096||!seen.add(next))throw new Hold("Paginación de categorías repetida.");
            }
            throw new Hold("Categorías incompletas.");
        }
        public List<JsonNode> orders(LocalDate day) {
            List<JsonNode> all=new ArrayList<>();Set<String> ids=new HashSet<>();
            for(int page=1;page<=200;page++){
                Response r=get("/orders/v2/ordersBulk?businessDate="+compact(day)+"&page="+page+"&pageSize=100");
                List<JsonNode> batch=requireArray(r.body);
                if(batch.size()>100)throw new Hold("Paginación Toast inesperada.");
                for(JsonNode order:batch)
                    if(!ids.add(guid(order.path("guid").asText())))throw new Hold("Pedido duplicado dentro de la paginación.");
                all.addAll(batch);
                if(batch.size()<100&&!NEXT.matcher(r.headers.firstValue("link").orElse("")).find())return all;
                pause(500);
            }
            throw new Hold("Paginación de pedidos incompleta.");
        }
        public List<String> refundIds(LocalDate day){
            var rows=requireArray(get("/orders/v2/payments?refundBusinessDate="+compact(day)).body);
            if(rows.size()>300)throw new Hold("Demasiadas devoluciones para una lectura segura.");
            var ids=new ArrayList<String>();for(JsonNode el:rows){
                if(!el.isTextual())throw new Hold("Identificador de pago inválido.");
                ids.add(guid(el.asText()));
            }
            return ids;
        }
        public JsonNode payment(String id) {var body=get("/orders/v2/payments/"+guid(id)).body;pause(250);return body;}
        public JsonNode order(String id) {return get("/orders/v2/orders/"+guid(id)).body;}
        private List<JsonNode> requireArray(JsonNode node) {
            if(!node.isArray())throw new Hold("Respuesta Toast inesperada.");
            return array(node);
        }
        private void pause(long millis){
            try{
                if(deadline-System.nanoTime()<TimeUnit.MILLISECONDS.toNanos(millis))throw new Hold("Tiempo de lectura Toast agotado; reintentar.");
                Thread.sleep(millis);
            } catch(InterruptedException e){Thread.currentThread().interrupt();throw new Hold("Lectura Toast interrumpida.");}
        }
        private String compact(LocalDate d){return d.toString().replace("-","");}
    }

    // A streaming subscriber bounds untrusted data before buffering; request.get also covers slow response bodies.
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final int limit;
        private final CompletableFuture<byte[]> result=new CompletableFuture<>();
        private final ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        private Flow.Subscription subscription;
        LimitedBody(int limit){this.limit=limit;}
        public CompletionStage<byte[]> getBody(){return result;}
        public void onSubscribe(Flow.Subscription s){subscription=s;s.request(1);}
        public void onNext(List<ByteBuffer> buffers){
            if(result.isDone())return;
            for(ByteBuffer b:buffers){
                if(b.remaining()>limit-bytes.size()){
                    subscription.cancel();result.completeExceptionally(new IllegalArgumentException("Response too large"));return;
                }
                byte[] chunk=new byte[b.remaining()];b.get(chunk);bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }
        public void onError(Throwable e){result.completeExceptionally(e);}
        public void onComplete(){result.complete(bytes.toByteArray());}
    }
}
