package com.barstock.orders;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.*;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;

@Component
public class OrderMail {
    private final String host, username, password, from;
    private final int port;
    private final boolean enabled;
    public OrderMail(@Value("${BARSTOCK_PO_MAIL_ENABLED:false}") boolean enabled,
        @Value("${BARSTOCK_PO_SMTP_HOST:}") String host,@Value("${BARSTOCK_PO_SMTP_PORT:587}") int port,
        @Value("${BARSTOCK_PO_SMTP_USERNAME:}") String username,@Value("${BARSTOCK_PO_SMTP_PASSWORD:}") String password,
        @Value("${BARSTOCK_PO_MAIL_FROM:}") String from) {
        this.enabled=enabled;this.host=host;this.port=port;this.username=username;this.password=password;this.from=from;
    }
    public String disabledReason(){
        if(!enabled)return "Envío de pedidos deshabilitado. Solicita configuración SMTP al administrador.";
        if(host.isBlank()||username.isBlank()||password.isBlank()||!validEmail(from)||port<1||port>65535)
            return "Configuración SMTP incompleta.";
        return null;
    }
    public static boolean validEmail(String value){
        if(value==null||value.isBlank()||value.length()>180||value.contains("\r")||value.contains("\n"))return false;
        try{InternetAddress address=new InternetAddress(value,true);address.validate();return address.getPersonal()==null&&value.equals(address.getAddress())&&value.contains("@");}
        catch(Exception ex){return false;}
    }
    public void send(PurchaseOrders.Snapshot snapshot,String html,byte[] csv,byte[] pdf) throws Exception {
        if(disabledReason()!=null)throw new IllegalStateException("SMTP disabled");
        var sender=new JavaMailSenderImpl();sender.setHost(host);sender.setPort(port);sender.setUsername(username);sender.setPassword(password);
        var properties=sender.getJavaMailProperties();
        properties.setProperty("mail.smtp.auth","true");properties.setProperty("mail.smtp.starttls.enable","true");
        properties.setProperty("mail.smtp.starttls.required","true");properties.setProperty("mail.smtp.ssl.checkserveridentity","true");
        properties.setProperty("mail.smtp.connectiontimeout","8000");properties.setProperty("mail.smtp.timeout","12000");properties.setProperty("mail.smtp.writetimeout","12000");
        sender.send(buildMessage(sender,snapshot,html,csv,pdf));
    }
    MimeMessage buildMessage(JavaMailSenderImpl sender,PurchaseOrders.Snapshot snapshot,String html,byte[] csv,byte[] pdf) throws Exception {
        var message=sender.createMimeMessage();
        var mime=new MimeMessageHelper(message,true,StandardCharsets.UTF_8.name());
        mime.setFrom(from);mime.setTo(snapshot.recipient());mime.setReplyTo(snapshot.replyTo());
        mime.setSubject("New order from "+snapshot.customerName()+" (Order #"+snapshot.number()+")");
        mime.setText("Order #"+snapshot.number()+"\nSee attached order documents.",html);
        mime.addAttachment(snapshot.number()+"-order.csv",new ByteArrayResource(csv),"text/csv");
        mime.addAttachment(snapshot.number()+"-order.pdf",new ByteArrayResource(pdf),"application/pdf");
        return message;
    }
}
