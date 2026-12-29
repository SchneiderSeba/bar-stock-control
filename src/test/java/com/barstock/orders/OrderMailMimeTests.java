package com.barstock.orders;

import jakarta.mail.*;
import jakarta.mail.internet.*;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class OrderMailMimeTests {
    @Test void buildsExactMimeMessageWithoutOpeningSmtpConnection() throws Exception {
        var mail=new OrderMail(true,"smtp.example.invalid",587,"test","fictional","sender@example.invalid");
        byte[] csv="index,product_code\r\n0,SYNTHETIC\r\n".getBytes(StandardCharsets.UTF_8);
        byte[] pdf="%PDF synthetic test bytes".getBytes(StandardCharsets.UTF_8);
        var snapshot=new PurchaseOrders.Snapshot("BS-TEST",1L,"Synthetic supplier","supplier@example.invalid",
            LocalDate.of(2027,1,1),"Example venue","42","1 Example Street","1234","venue@example.invalid","test",List.of(),BigDecimal.ZERO);
        var message=mail.buildMessage(new JavaMailSenderImpl(),snapshot,"<html><body>Order details</body></html>",csv,pdf);
        var encoded=new ByteArrayOutputStream();message.writeTo(encoded);
        var decoded=new MimeMessage(Session.getInstance(new Properties()),new ByteArrayInputStream(encoded.toByteArray()));
        assertEquals("supplier@example.invalid",decoded.getRecipients(Message.RecipientType.TO)[0].toString());
        assertEquals("venue@example.invalid",decoded.getReplyTo()[0].toString());
        assertEquals("New order from Example venue (Order #BS-TEST)",decoded.getSubject());
        var content=new HashMap<String,byte[]>();
        inspect(decoded,content);
        assertArrayEquals(csv,content.get("BS-TEST-order.csv"));
        assertArrayEquals(pdf,content.get("BS-TEST-order.pdf"));
        assertEquals(2,content.size());
    }
    private void inspect(Part part,Map<String,byte[]> found)throws Exception{
        if(part.getFileName()!=null){found.put(part.getFileName(),part.getInputStream().readAllBytes());return;}
        if(part.isMimeType("multipart/*")){
            var multi=(Multipart)part.getContent();
            for(int i=0;i<multi.getCount();i++)inspect(multi.getBodyPart(i),found);
        }
    }
}
