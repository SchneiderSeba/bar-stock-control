package com.barstock.orders;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.barstock.model.PurchaseOrder.DeliveryStatus;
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
    @Value("${BARSTOCK_MANAGERS_MAIL_ENABLED:false}") private boolean reportEnabled;
    private final ObjectMapper json;
    private final HttpClient client;
    @org.springframework.beans.factory.annotation.Autowired(required=false) private com.barstock.telemetry.MyAdminTelemetry telemetry;
    private void observed(String state){if(telemetry!=null)telemetry.emailService(state);}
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
        return lookupDisabledReason();
    }
    public String lookupDisabledReason(){
        try {
            var uri=URI.create(baseUrl);
            if(!Set.of("http","https").contains(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null||
                !uri.getPath().isEmpty()||uri.getQuery()!=null||uri.getFragment()!=null||token.length()<32)
                return "Configuración del servicio de correo incompleta.";
        } catch(Exception ex){return "Configuración del servicio de correo incompleta.";}
        return null;
    }
    public String availabilityReason(){return availability(disabledReason(),"/status");}
    /** Managers Notes never inherits the purchase order enable flag. */
    public String reportDisabledReason(){
        return reportEnabled ? lookupDisabledReason() : "Envío de Managers Notes deshabilitado. Solicita configuración al administrador.";
    }
    public String reportAvailabilityReason(){return availability(reportDisabledReason(),"/report-status");}
    public String reportAvailabilityReasonV3(){return availability(reportDisabledReason(),"/report-status",true);}
    private String availability(String disabled,String path){return availability(disabled,path,false);}
    private String availability(String disabled,String path,boolean modern){
        if(disabled!=null)return disabled;
        try{
            var response=client.send(request(path,Duration.ofMillis(1600)).GET().build(),HttpResponse.BodyHandlers.ofString());
            var body=json.readTree(response.body());
            if(response.statusCode()==200&&"ready".equals(body.path("code").asText())){
                observed("up");
                if(modern&&body.path("reportTemplate").asInt()!=3)return "El servicio de correo necesita actualizarse al formato Managers Notes v3.";
                return null;
            }
            observed("down");
            if(response.statusCode()==503&&"not_configured".equals(body.path("code").asText()))
                return "Servicio de correo activo; Resend aún no está configurado.";
            return "Servicio de correo no disponible. Revisa su configuración.";
        }catch(InterruptedException ex){Thread.currentThread().interrupt();return "Consulta de correo interrumpida.";}
        catch(Exception ex){observed("down");return path.equals("/status")?"Servicio de correo no disponible. Puedes guardar pedidos y descargarlos.":"Servicio de correo no disponible. Puedes guardar el informe y descargar el PDF.";}
    }
    public static boolean validEmail(String value){
        if(value==null||value.isBlank()||value.length()>180||value.contains("\r")||value.contains("\n"))return false;
        try{InternetAddress address=new InternetAddress(value,true);address.validate();return address.getPersonal()==null&&value.equals(address.getAddress())&&value.contains("@");}
        catch(Exception ex){return false;}
    }
    public static class SendFailure extends Exception {
        private final String code;private final boolean notAttempted;
        public SendFailure(String code,boolean notAttempted){super(code);this.code=code;this.notAttempted=notAttempted;}
        public String code(){return code;}public boolean notAttempted(){return notAttempted;}
    }
    private HttpRequest.Builder request(String path,Duration timeout) {
        return HttpRequest.newBuilder(URI.create(baseUrl+path)).timeout(timeout).header("Authorization","Bearer "+token);
    }
    public static boolean validReceipt(String value){return value!=null&&value.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");}
    private static String subject(PurchaseOrders.Snapshot snapshot){return "New order from "+snapshot.customerName()+" (Order #"+snapshot.number()+")";}
    public String send(PurchaseOrders.Snapshot snapshot,String html,byte[] csv,byte[] pdf) throws Exception {
        if(disabledReason()!=null)throw new SendFailure("not_configured",true);
        var payload=Map.of("number",snapshot.number(),"recipient",snapshot.recipient(),"replyTo",snapshot.replyTo(),
            "subject",subject(snapshot),
            "html",html,"csv",Base64.getEncoder().encodeToString(csv),"pdf",Base64.getEncoder().encodeToString(pdf));
        return sendPayload("/send",payload);
    }
    public String sendManagersReport(String reference,String recipient,String location,java.time.LocalDate date,byte[] pdf) throws SendFailure {
        if(reportDisabledReason()!=null)throw new SendFailure("not_configured",true);
        return sendPayload("/send-managers-report",Map.of("reference",reference,"recipient",recipient,"location",location,
            "date",date.toString(),"pdf",Base64.getEncoder().encodeToString(pdf)));
    }
    public String sendManagersReportV3(String reference,String recipient,String location,java.time.LocalDate date,byte[] pdf,Object presentation) throws SendFailure {
        if(reportDisabledReason()!=null)throw new SendFailure("not_configured",true);
        return sendPayload("/send-managers-report-v3",Map.of("reference",reference,"recipient",recipient,"location",location,
            "date",date.toString(),"pdf",Base64.getEncoder().encodeToString(pdf),"report",presentation));
    }
    private String sendPayload(String path,Map<String,?> payload)throws SendFailure {
        try {
            var response=client.send(request(path,Duration.ofSeconds(12))
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build(),
                HttpResponse.BodyHandlers.ofString());
            var body=json.readTree(response.body());String code=body.path("code").asText();
            if(response.statusCode()==200&&"accepted".equals(code)&&body.path("attempted").asBoolean()&&
                body.path("messageId").isTextual()&&validReceipt(body.path("messageId").asText()))return body.path("messageId").asText().toLowerCase(Locale.ROOT);
            if(body.has("attempted")&&body.path("attempted").isBoolean()&&!body.path("attempted").asBoolean()&&
                Set.of("not_configured","busy","invalid_request","unauthorized").contains(code)&&
                Set.of(400,401,413,415,503).contains(response.statusCode()))
                throw new SendFailure(code,true);
            // An older service explicitly rejected the new versioned route before contacting Resend.
            if(path.equals("/send-managers-report-v3")&&response.statusCode()==404&&"not_found".equals(code)&&
                body.has("attempted")&&body.path("attempted").isBoolean()&&!body.path("attempted").asBoolean())
                throw new SendFailure("not_configured",true);
            if(response.statusCode()==502&&Set.of("provider_rejected","provider_uncertain").contains(code))
                throw new SendFailure(code,false);
            throw new SendFailure("transport_uncertain",false);
        }catch(SendFailure ex){throw ex;}
        catch(InterruptedException ex){Thread.currentThread().interrupt();throw new SendFailure("transport_uncertain",false);}
        catch(Exception ex){throw new SendFailure("transport_uncertain",false);}
    }
    public static class LookupFailure extends Exception {
        private final String code;
        public LookupFailure(String code){super(code);this.code=code;}
        public String code(){return code;}
    }
    // Only the private service can query Resend. The provider payload is never passed through.
    public DeliveryStatus lookup(String receipt,PurchaseOrders.Snapshot snapshot)throws LookupFailure {
        return lookupReceipt(receipt,snapshot.recipient(),subject(snapshot));
    }
    public DeliveryStatus lookupManagersReport(String receipt,String recipient,String subject)throws LookupFailure {
        return lookupReceipt(receipt,recipient,subject);
    }
    private DeliveryStatus lookupReceipt(String receipt,String recipient,String subject)throws LookupFailure {
        if(lookupDisabledReason()!=null)throw new LookupFailure("not_configured");
        if(!validReceipt(receipt))throw new LookupFailure("invalid_receipt");
        try{
            var body=Map.of("messageId",receipt,"recipient",recipient,"subject",subject);
            var response=client.send(request("/delivery-status",Duration.ofSeconds(10))
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
            var result=json.readTree(response.body());String code=result.path("code").asText();
            if(response.statusCode()==200&&"verified".equals(code)&&receipt.equalsIgnoreCase(result.path("messageId").asText()))
                try{return DeliveryStatus.valueOf(result.path("deliveryStatus").asText());}catch(IllegalArgumentException ex){throw new LookupFailure("lookup_unavailable");}
            if(Set.of("lookup_not_configured","busy","receipt_unverified").contains(code))throw new LookupFailure(code);
            throw new LookupFailure("lookup_unavailable");
        }catch(LookupFailure ex){throw ex;}
        catch(InterruptedException ex){Thread.currentThread().interrupt();throw new LookupFailure("lookup_unavailable");}
        catch(Exception ex){throw new LookupFailure("lookup_unavailable");}
    }
}
