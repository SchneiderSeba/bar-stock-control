package com.barstock.orders;

import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.io.*;
import java.util.*;

final class OrderDocuments {
    record Documents(String html,String csv,byte[] pdf){}
    static Documents create(PurchaseOrders.Snapshot order){
        return new Documents(html(order),csv(order),pdf(order));
    }
    private static String money(java.math.BigDecimal amount){return amount==null?"":"€"+amount.setScale(2).toPlainString();}
    private static String qty(java.math.BigDecimal amount){return amount.stripTrailingZeros().toPlainString();}
    private static String escape(String text){
        return text.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;").replace("\n","<br>");
    }
    private static String cell(String text){
        // Excel must not execute a supplier-controlled SKU/name or comment as formula.
        String stripped=text.stripLeading();
        if(!stripped.isEmpty()&&"=+-@\t\r\n".indexOf(stripped.charAt(0))>=0)text="'"+text;
        if(!text.isEmpty()&&"\t\r\n".indexOf(text.charAt(0))>=0)text="'"+text;
        return "\""+text.replace("\"","\"\"")+"\"";
    }
    private static String csv(PurchaseOrders.Snapshot o){
        var b=new StringBuilder("index,product_code,product_name,quantity,unit,unit_price,total_price,customer_number,order_number,customer_name,comments,requested_delivery_date,delivery_address,order_phone_number,reply_to\r\n");
        int index=0;
        for(var l:o.lines()){
            b.append(String.join(",",List.of(Integer.toString(index++),l.sku(),l.name(),qty(l.quantity()),l.unit(),money(l.unitPrice()),money(l.total()),
                o.customerNumber(),o.number(),o.customerName(),o.comment(),o.deliveryDate().toString(),o.deliveryAddress(),o.phone(),o.replyTo()).stream().map(OrderDocuments::cell).toList())).append("\r\n");
        }
        return b.toString();
    }
    private static String html(PurchaseOrders.Snapshot o) {
        var b=new StringBuilder("<!doctype html><html lang='en'><body style='font-family:Arial,sans-serif;color:#17251e;background:#f4f7f5;padding:20px'>"
            +"<div style='max-width:680px;margin:auto;background:#fff;border:1px solid #d5e0da;padding:24px'>"
            +"<h1 style='background:#126b49;color:white;padding:18px;text-align:center'>"+escape(o.locationId()==null?"BarStock":o.customerName())+"</h1><h2 style='text-align:center'>Order #"+escape(o.number())+"</h2>"
            +"<p>"+contact(o)+": <strong>"+escape(o.replyTo())+"</strong> "+escape(o.phone())+"</p>"
            +"<h3>Customer details</h3><p><strong>Customer name</strong><br>"+escape(o.customerName())+"<br><strong>Customer number</strong><br>"+escape(o.customerNumber())
            +"<br><strong>Requested delivery date</strong><br>"+o.deliveryDate()+"<br><strong>Delivery address</strong><br>"+escape(o.deliveryAddress())+"</p>"
            +"<p><strong>Comment</strong><br>"+escape(o.comment())+"</p><h3>Order details</h3><table style='border-collapse:collapse;width:100%;font-size:13px' cellpadding='8'>"
            +"<thead style='background:#ddf0e5'><tr><th>Product code</th><th>Product name</th><th>Qty</th><th>Unit</th>"+(o.total()==null?"":"<th>Unit price</th><th>Total</th>")+"</tr></thead><tbody>");
        for(var l:o.lines()){
            b.append("<tr style='border-bottom:1px solid #d5e0da'>");
            var fields=new ArrayList<>(List.of(l.sku(),l.name(),qty(l.quantity()),l.unit()));
            if(o.total()!=null)fields.addAll(List.of(money(l.unitPrice()),money(l.total())));
            for(var field:fields)b.append("<td>").append(escape(field)).append("</td>");
            b.append("</tr>");
        }
        b.append("</tbody></table>");
        if(o.total()!=null)b.append("<h3 style='text-align:right;color:#126b49'>Total "+money(o.total())+"</h3>");
        return b.append("<hr><p>Sent using BarStock</p></div></body></html>").toString();
    }

    private static String contact(PurchaseOrders.Snapshot o){
        return o.locationId()==null?"For shortages or product replacements, please contact the restaurant":"For any questions or issues, please contact the Bar Manager";
    }
    private static byte[] pdf(PurchaseOrders.Snapshot o){
        try(PDDocument doc=new PDDocument();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            var p=new Pages(doc,o.number(),o.locationId()==null?"BarStock":o.customerName(),o.total()!=null);
            p.heading("Customer details");
            p.paragraph("Customer name: "+o.customerName());
            p.paragraph("Customer number: "+o.customerNumber());
            p.paragraph("Requested delivery date: "+o.deliveryDate());
            p.paragraph("Delivery address: "+o.deliveryAddress());
            p.paragraph(contact(o)+": "+o.replyTo()+" "+o.phone());
            if(!o.comment().isBlank())p.paragraph("Comment: "+o.comment());
            p.heading("Order details");
            p.gridHeader();
            for(var line:o.lines()){
                var fields=new ArrayList<>(List.of(line.sku(),line.name(),qty(line.quantity()),line.unit()));
                if(o.total()!=null)fields.addAll(List.of(money(line.unitPrice()),money(line.total())));
                p.row(fields);
            }
            if(o.total()!=null){p.ensure(30);p.heading("Total: "+money(o.total()));}
            p.close();doc.save(out);
            return out.toByteArray();
        }catch(IllegalArgumentException ex){
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"El PDF requiere caracteres compatibles con el alfabeto latino. Revisa los datos del pedido.");
        }catch(IOException ex){throw new IllegalStateException("Cannot create purchase documents",ex);}
    }
    private static class Pages {
        private final PDDocument doc;
        private final String number,brand;
        private final boolean priced;
        private final PDFont normal=new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        private final PDFont bold=new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        private PDPageContentStream stream;
        private float y;
        private final float[] widths;
        Pages(PDDocument doc,String number,String brand,boolean priced)throws IOException{
            this.doc=doc;this.number=number;this.brand=brand;this.priced=priced;
            widths=priced?new float[]{75,165,46,74,78,78}:new float[]{90,240,54,132};
            page();
        }
        void close()throws IOException{if(stream!=null)stream.close();}
        void page()throws IOException{
            close();
            PDPage page=new PDPage(PDRectangle.A4);doc.addPage(page);
            stream=new PDPageContentStream(doc,page);
            y=798;
            var title=wrap(brand,17,504,bold);
            float titleHeight=Math.max(30,18*title.size()+12);
            stream.setNonStrokingColor(new java.awt.Color(18,107,73));stream.addRect(36,y+16-titleHeight,516,titleHeight);stream.fill();
            for(int i=0;i<title.size();i++)text(title.get(i),42,y-4-i*18,17,bold,true);
            y-=titleHeight+8;
            text("Order #"+number,36,y,11,bold,false);y-=22;
        }
        void ensure(float height)throws IOException{if(y-height<40)page();}
        void text(String value,float x,float y,float size,PDFont font,boolean white)throws IOException{
            if(white)stream.setNonStrokingColor(new java.awt.Color(255,255,255));else stream.setNonStrokingColor(new java.awt.Color(25,36,32));
            stream.beginText();stream.setFont(font,size);stream.newLineAtOffset(x,y);stream.showText(value);stream.endText();
        }
        float length(String value,float size,PDFont font)throws IOException{return font.getStringWidth(value)*size/1000f;}
        List<String> wrap(String value,float size,float width,PDFont font)throws IOException{
            List<String> lines=new ArrayList<>();
            for(String raw:value.split("\n",-1)){
                StringBuilder line=new StringBuilder();
                for(int offset=0;offset<raw.length();){
                    int cp=raw.codePointAt(offset);String c=new String(Character.toChars(cp));offset+=Character.charCount(cp);
                    if(line.length()>0&&length(line+c,size,font)>width){lines.add(line.toString());line.setLength(0);}
                    line.append(c);
                }
                lines.add(line.toString());
            }
            return lines;
        }
        void paragraph(String value)throws IOException{
            for(String line:wrap(value,10,516,normal)){ensure(16);text(line,36,y,10,normal,false);y-=13;}y-=5;
        }
        void heading(String value)throws IOException{
            ensure(25);text(value,36,y,13,bold,false);y-=24;
        }
        void gridHeader()throws IOException{
            ensure(22);
            stream.setNonStrokingColor(new java.awt.Color(221,240,229));stream.addRect(36,y-10,516,22);stream.fill();
            float x=36;
            var fields=priced?List.of("Product code","Product name","Qty","Unit","Unit price","Total"):List.of("Product code","Product name","Qty","Unit");
            for(int i=0;i<fields.size();i++){text(fields.get(i),x+3,y,9,bold,false);x+=widths[i];}
            y-=22;
        }
        void row(List<String> value)throws IOException{
            List<List<String>> wrapped=new ArrayList<>();int max=1;
            for(int i=0;i<value.size();i++){var lines=wrap(value.get(i),9,widths[i]-6,normal);wrapped.add(lines);max=Math.max(max,lines.size());}
            int pos=0;
            while(pos<max){
                if(y<55){page();gridHeader();}
                int available=Math.max(1,(int)((y-55)/12)+1);int count=Math.min(max-pos,available);
                float x=36;
                for(int i=0;i<wrapped.size();i++){
                    var lines=wrapped.get(i);
                    for(int j=0;j<count&&pos+j<lines.size();j++)text(lines.get(pos+j),x+3,y-j*12,9,normal,false);
                    x+=widths[i];
                }
                float lastBaseline=y-(count-1)*12;
                float separator=lastBaseline-5;
                stream.setStrokingColor(new java.awt.Color(213,224,218));stream.moveTo(36,separator);stream.lineTo(552,separator);stream.stroke();
                y=lastBaseline-20;
                pos+=count;
                if(pos<max){page();gridHeader();}
            }
        }
    }
}
