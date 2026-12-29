package com.barstock.orders;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

@Component
public class OrderMail {
    private final String baseUrl, token, defaultReplyTo;
    private final boolean enabled;
    private final ObjectMapper json;
    private final HttpClient client;
    public OrderMail(@Value("${BARSTOCK_PO_MAIL_ENABLED:false}") boolean enabled,
        @Value("${BARSTOCK_PO_MAIL_URL:}") String baseUrl,
        @Value("${BARSTOCK_PO_MAIL_TOKEN:}") String token,
        @Value("${BARSTOCK_PO_DEFAULT_REPLY_TO:}") String defaultReplyTo,ObjectMapper json) {
        this.enabled=enabled;this.baseUrl=baseUrl.replaceAll("/+$","");this.token=token;this.defaultReplyTo=defaultReplyTo;
        this.json=json;this.client=HttpClient.newBuilder().connectTimeout(Duration.ofMillis(1200))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    }
    public String defaultReplyTo(){return validEmail(defaultReplyTo)?defaultReplyTo:"";}
    public String disabledReason(){
        if(!enabled)return "Envío de pedidos deshabilitado. Solicita configuración al administrador.";
        try {
            var uri=URI.create(baseUrl);
            if(!Set.of("http","https").contains(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null||
                !uri.getPath().isEmpty()||uri.getQuery()!=null||uri.getFragment()!=null||token.length()<32)
                return "Configuración del servicio de correo incompleta.";
        } catch(Exception ex){return "Configuración del servicio de correo incompleta.";}
        return null;
    }
    public String availabilityReason(){
        String disabled=disabledReason();if(disabled!=null)return disabled;
        try{
            var response=client.send(request("/status",Duration.ofMillis(1600)).GET().build(),HttpResponse.BodyHandlers.ofString());
            var body=json.readTree(response.body());
            if(response.statusCode()==200&&"ready".equals(body.path("code").asText()))return null;
            if(response.statusCode()==503&&"not_configured".equals(body.path("code").asText()))
                return "Servicio de correo activo; Resend aún no está configurado.";
            return "Servicio de correo no disponible. Revisa su configuración.";
        }catch(InterruptedException ex){Thread.currentThread().interrupt();return "Consulta de correo interrumpida.";}
        catch(Exception ex){return "Servicio de correo no disponible. Puedes guardar pedidos y descargarlos.";}
    }
    public static boolean validEmail(String value){
        if(value==null||value.isBlank()||value.length()>180||value.contains("\r")||value.contains("\n"))return false;
        try{InternetAddress address=new InternetAddress(value,true);address.validate();return address.getPersonal()==null&&value.equals(address.getAddress())&&value.contains("@");}
        catch(Exception ex){return false;}
    }
    public static class SendFailure extends Exception {
        private final String code;private final boolean notAttempted;
        SendFailure(String code,boolean notAttempted){super(code);this.code=code;this.notAttempted=notAttempted;}
        public String code(){return code;}public boolean notAttempted(){return notAttempted;}
    }
    private HttpRequest.Builder request(String path,Duration timeout) {
        return HttpRequest.newBuilder(URI.create(baseUrl+path)).timeout(timeout).header("Authorization","Bearer "+token);
    }
    public void send(PurchaseOrders.Snapshot snapshot,String html,byte[] csv,byte[] pdf) throws Exception {
        if(disabledReason()!=null)throw new SendFailure("not_configured",true);
        var payload=Map.of("number",snapshot.number(),"recipient",snapshot.recipient(),"replyTo",snapshot.replyTo(),
            "subject","New order from "+snapshot.customerName()+" (Order #"+snapshot.number()+")",
            "html",html,"csv",Base64.getEncoder().encodeToString(csv),"pdf",Base64.getEncoder().encodeToString(pdf));
        try {
            var response=client.send(request("/send",Duration.ofSeconds(12))
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build(),
                HttpResponse.BodyHandlers.ofString());
            var body=json.readTree(response.body());String code=body.path("code").asText();
            if(response.statusCode()==200&&"accepted".equals(code)&&body.path("attempted").asBoolean()&&
                body.hasNonNull("messageId")&&!body.path("messageId").asText().isBlank())return;
            if(body.has("attempted")&&body.path("attempted").isBoolean()&&!body.path("attempted").asBoolean()&&
                Set.of("not_configured","busy","invalid_request","unauthorized").contains(code)&&
                Set.of(400,401,413,415,503).contains(response.statusCode()))
                throw new SendFailure(code,true);
            if(response.statusCode()==502&&Set.of("provider_rejected","provider_uncertain").contains(code))
                throw new SendFailure(code,false);
            throw new SendFailure("transport_uncertain",false);
        }catch(SendFailure ex){throw ex;}
        catch(InterruptedException ex){Thread.currentThread().interrupt();throw new SendFailure("transport_uncertain",false);}
        catch(Exception ex){throw new SendFailure("transport_uncertain",false);}
    }
}
