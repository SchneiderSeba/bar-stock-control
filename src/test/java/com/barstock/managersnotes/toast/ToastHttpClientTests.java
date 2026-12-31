package com.barstock.managersnotes.toast;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.*;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static com.barstock.managersnotes.toast.ToastSalesCalculatorTests.id;

class ToastHttpClientTests {
    private static void reply(HttpExchange exchange,int status,String text)throws IOException{
        byte[] body=text.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type","application/json");
        exchange.sendResponseHeaders(status,body.length);
        try(var stream=exchange.getResponseBody()){stream.write(body);}
    }
    @Test void authenticatesThenReadsAllPagesAndRejectsRedirectAndRateLimit()throws Exception{
        var server=HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"),0),0);
        AtomicInteger orders=new AtomicInteger(),cats=new AtomicInteger(),redirect=new AtomicInteger();
        ObjectMapper json=new ObjectMapper();
        String restaurant=id("http-fixture");
        server.createContext("/authentication/v1/authentication/login",ex->{
            try{
                if(!"POST".equals(ex.getRequestMethod())){reply(ex,405,"{}");return;}
                var body=json.readTree(ex.getRequestBody());
                if(!"synthetic-client".equals(body.path("clientId").asText())||!"synthetic-secret".equals(body.path("clientSecret").asText())){reply(ex,403,"{}");return;}
                reply(ex,200,"{\"token\":{\"accessToken\":\"synthetic-token\"}}");
            }finally{ex.close();}
        });
        server.createContext("/config/v2/salesCategories",ex->{
            try{
                if(!valid(ex,restaurant)){reply(ex,403,"{}");return;}
                if(cats.incrementAndGet()==1){ex.getResponseHeaders().set("toast-next-page-token","next token");reply(ex,200,"[{}]");}
                else if(ex.getRequestURI().getQuery().contains("next+token"))reply(ex,200,"[{}]");
                else reply(ex,400,"{}");
            }finally{ex.close();}
        });
        server.createContext("/orders/v2/ordersBulk",ex->{
            try{
                if(!valid(ex,restaurant)){reply(ex,403,"{}");return;}
                int n=orders.incrementAndGet();var rows=json.createArrayNode();
                if(n==1){for(int i=0;i<100;i++)rows.addObject().put("guid",id("page-"+i));}
                else if(n==2)rows.addObject().put("guid",id("last-page"));
                else {reply(ex,429,"{\"detail\":\"must not surface raw provider text\"}");return;}
                reply(ex,200,rows.toString());
            }finally{ex.close();}
        });
        server.createContext("/orders/v2/payments",ex->{
            try{
                if(!valid(ex,restaurant)){reply(ex,403,"{}");return;}
                ex.getResponseHeaders().set("Location","/redirect-target");reply(ex,302,"{}");
            }finally{ex.close();}
        });
        server.createContext("/redirect-target",ex->{redirect.incrementAndGet();reply(ex,200,"[]");ex.close();});
        server.start();
        try{
            var client=new ToastHttpClient(json,"http://127.0.0.1:"+server.getAddress().getPort())
                .open(restaurant,new ToastSecretBox.Credentials("synthetic-client","synthetic-secret"));
            assertEquals(2,client.categories().size());assertEquals(2,cats.get());
            assertEquals(101,client.orders(LocalDate.of(2026,1,1)).size());assertEquals(2,orders.get());
            var limited=assertThrows(ToastSalesCalculator.Hold.class,()->client.orders(LocalDate.of(2026,1,1)));
            assertTrue(limited.getMessage().contains("limitó"));assertFalse(limited.getMessage().contains("must not surface"));
            assertThrows(ToastSalesCalculator.Hold.class,()->client.refundIds(LocalDate.of(2026,1,1)));
            assertEquals(0,redirect.get());
            assertThrows(ToastSalesCalculator.Hold.class,()->client.order("../arbitrary"));
        }finally{server.stop(0);}
    }
    private static boolean valid(HttpExchange e,String restaurant){
        return e.getRequestMethod().equals("GET")&&"Bearer synthetic-token".equals(e.getRequestHeaders().getFirst("Authorization"))
           &&restaurant.equals(e.getRequestHeaders().getFirst("Toast-Restaurant-External-ID"))&&e.getRequestBody()!=null;
    }
}
