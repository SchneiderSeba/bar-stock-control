package com.barstock.managersnotes.mail;

import com.barstock.managersnotes.ManagersNoteView;
import com.barstock.service.BusinessCalendar;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.*;
import java.awt.Color;
import java.io.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Server-generated PDF. No HTML rendering, external assets or formula evaluation. */
final class ManagersNoteDocuments {
    record Sales(String state,BigDecimal todayFood,BigDecimal todayTotal,BigDecimal priorFood,BigDecimal priorTotal,
                 LocalDate priorDate,Instant updatedAt,Integer pendingChecks,Integer carriedChecks,
                 Integer missingChecks,Integer duplicateChecks,Integer historicalPending,Integer unknownCategories,
                 boolean approvedEmpty,boolean approvedPriorEmpty) {}
    record Snapshot(ManagersNoteView report,Sales sales){}
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd/MM/uuuu",Locale.ROOT);
    private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm",Locale.ROOT).withZone(BusinessCalendar.ZONE);
    private static final Color GREEN=new Color(18,107,73),INK=new Color(25,36,32),MUTED=new Color(75,90,83),
        LIGHT=new Color(231,245,237),DIVIDER=new Color(213,224,218);
    static String label(LocalDate date){return DATE.format(date);}
    static String filename(LocalDate date){return "Managers-Notes-"+date+".pdf";}
    static String subject(String location,LocalDate date,String ref){
        return location+" — Managers Notes | "+label(date)+" [Report #"+ref+"]";
    }
    static String subjectPreview(String location,LocalDate date){return location+" — Managers Notes | "+label(date);}
    static byte[] create(Snapshot data){
        try(PDDocument doc=new PDDocument();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            var report=data.report();var sales=data.sales();
            var pages=new Pages(doc,report.locationName(),report.date(),report.state());
            pages.heading("Sales summary");
            pages.small("Toast snapshot: "+sales.state()+"  |  Last update: "+time(sales.updatedAt()));
            pages.salesRow("Net sales",label(report.date()),label(sales.priorDate()),true);
            pages.salesRow("Food",money(sales.todayFood()),money(sales.priorFood()),false);
            pages.salesRow("Total",money(sales.todayTotal()),money(sales.priorTotal()),false);
            if(sales.todayTotal()!=null&&sales.priorTotal()!=null){
                var change=sales.todayTotal().subtract(sales.priorTotal());
                pages.paragraph("Total variance: "+(change.signum()>0?"+":"")+money(change));
            }
            if(sales.pendingChecks()!=null||sales.carriedChecks()!=null)
                pages.small("Checks pending: "+number(sales.pendingChecks())+"  |  Carried from earlier dates: "+number(sales.carriedChecks()));
            if(sales.missingChecks()!=null||sales.duplicateChecks()!=null||sales.historicalPending()!=null||sales.unknownCategories()!=null)
                pages.small("Missing checks: "+number(sales.missingChecks())+"  |  Duplicates excluded: "+number(sales.duplicateChecks())+
                    "  |  Prior-date pending: "+number(sales.historicalPending())+"  |  Unknown categories: "+number(sales.unknownCategories()));
            if(sales.approvedEmpty())pages.small("No orders for selected date confirmed by an administrator.");
            if(sales.approvedPriorEmpty())pages.small("No orders for comparison date confirmed by an administrator.");
            for(var section:report.sections()){
                pages.heading(title(section.key()));
                pages.small("Responsible: "+shown(section.responsible()));
                if(section.notes().isEmpty())pages.paragraph("No notes recorded.");
                for(var note:section.notes()){
                    pages.paragraph(note.text());
                    pages.small("Initials: "+shown(note.initials())+"  |  "+shown(note.author())+"  |  "+time(note.updatedAt()));
                }
            }
            String previous="";
            for(var check:report.checklist()){
                if(!previous.equals(check.category())){
                    previous=check.category();pages.heading(title(previous)+" checklist");
                }
                pages.paragraph((check.completed()?"[X] ":"[ ] ")+check.label());
                if(check.completed()){
                    if(check.managerId()!=null)pages.small("Initials: "+shown(check.managerInitials())+"  |  Manager: "+shown(check.managerName())+
                        "  |  Recorded by: "+shown(check.author())+"  |  "+time(check.completedAt()));
                    else pages.small("Initials: "+shown(check.initials())+"  |  "+shown(check.author())+"  |  "+time(check.completedAt()));
                }
            }
            if(report.finalizedAt()!=null)pages.small("Finalized: "+time(report.finalizedAt())+"  |  "+shown(report.finalizedBy()));
            if(pages.fallback)pages.small("Unsupported glyphs are printed as [U+codepoint] to preserve their identity.");
            pages.close();doc.save(out);
            if(out.size()>1_500_000)throw new ResponseStatusException(HttpStatus.CONFLICT,"El PDF supera el tamaño permitido. Revisa las notas antes de enviar.");
            return out.toByteArray();
        }catch(IOException ex){throw new IllegalStateException("Cannot create report PDF",ex);}
    }
    private static String time(Instant instant){return instant==null?"—":TIME.format(instant);}
    private static String shown(String value){return value==null||value.isBlank()?"—":value;}
    private static String number(Integer value){return value==null?"—":value.toString();}
    private static String money(BigDecimal value){
        if(value==null)return "—";
        return (value.signum()<0?"-":"")+"€"+value.abs().setScale(2,RoundingMode.HALF_UP).toPlainString();
    }
    private static String title(String key){
        return switch(key==null?"":key.toUpperCase(Locale.ROOT)){
            case "OPENING" -> "Opening";
            case "CLOSING" -> "Closing";
            case "KITCHEN" -> "Kitchen";
            case "DAILY","MANAGER","DAILY_MANAGER" -> "Daily manager";
            default -> key==null?"Other":key.replace('_',' ');
        };
    }

    private static class Pages {
        private final PDDocument doc;
        private final String location,state;
        private final LocalDate day;
        private final PDFont normal=new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        private final PDFont bold=new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        private PDPageContentStream stream;
        private float y;
        private int page;
        private boolean fallback;
        Pages(PDDocument d,String location,LocalDate day,String state)throws IOException{
            this.doc=d;this.location=location;this.day=day;this.state=state;nextPage();
        }
        void close()throws IOException{if(stream!=null)stream.close();}
        void nextPage()throws IOException{
            close();PDPage sheet=new PDPage(PDRectangle.A4);doc.addPage(sheet);page++;
            stream=new PDPageContentStream(doc,sheet);
            var brand=wrap(location,15,486,bold);float top=806,height=48+brand.size()*18;
            stream.setNonStrokingColor(GREEN);stream.addRect(36,top-height,523,height);stream.fill();
            text("Managers Notes | "+label(day),48,top-18,14,bold,Color.WHITE);
            float at=top-38;for(String line:brand){text(line,48,at,15,bold,Color.WHITE);at-=18;}
            text(state.equals("FINALIZED")?"FINALIZED":"DRAFT • NOT FINAL",48,at+1,9,bold,Color.WHITE);
            y=top-height-22;
            text("BarStock   •   "+label(day)+"   •   Page "+page,36,28,8,normal,MUTED);
        }
        void ensure(float height)throws IOException{if(y-height<48)nextPage();}
        void text(String value,float x,float y,float size,PDFont font,Color color)throws IOException{
            stream.setNonStrokingColor(color);stream.beginText();stream.setFont(font,size);
            stream.newLineAtOffset(x,y);stream.showText(safe(value,font));stream.endText();
        }
        // Standard14 fonts are self-contained in server images. Show unsupported glyphs explicitly;
        // never silently drop an employee name or fail emailing an immutable finalized report.
        String safe(String value,PDFont font)throws IOException{
            StringBuilder b=new StringBuilder();for(int i=0;i<value.length();){
                int cp=value.codePointAt(i);i+=Character.charCount(cp);
                if(cp=='\t'){b.append("    ");continue;}
                String c=new String(Character.toChars(cp));
                try{if(Character.isISOControl(cp)||Character.getType(cp)==Character.FORMAT)throw new IllegalArgumentException();font.getStringWidth(c);b.append(c);}
                catch(IllegalArgumentException ex){fallback=true;b.append("[U+").append(Integer.toHexString(cp).toUpperCase(Locale.ROOT)).append(']');}
            }return b.toString();
        }
        float width(String s,float size,PDFont font)throws IOException{return font.getStringWidth(s)*size/1000f;}
        List<String> wrap(String value,float size,float max,PDFont font)throws IOException{
            var lines=new ArrayList<String>();
            for(String raw:shown(value).split("\\R",-1)){
                String safe=safe(raw,font);if(safe.isEmpty()){lines.add("");continue;}
                StringBuilder line=new StringBuilder();int lastSpace=-1;
                for(int offset=0;offset<safe.length();){
                    int cp=safe.codePointAt(offset);String c=new String(Character.toChars(cp));offset+=Character.charCount(cp);
                    if(line.length()>0&&width(line+c,size,font)>max){
                        if(lastSpace>0){lines.add(line.substring(0,lastSpace));String rest=line.substring(lastSpace+1);line.setLength(0);line.append(rest);}
                        else {lines.add(line.toString());line.setLength(0);}
                        lastSpace=line.lastIndexOf(" ");
                    }
                    if(c.equals(" "))lastSpace=line.length();
                    line.append(c);
                }
                lines.add(line.toString());
            }
            return lines;
        }
        void lines(String value,float size,float leading,PDFont font,Color color)throws IOException{
            for(String line:wrap(value,size,523,font)){ensure(leading+3);text(line,36,y,size,font,color);y-=leading;}
        }
        void paragraph(String value)throws IOException{lines(value,10,14,normal,INK);y-=4;}
        void small(String value)throws IOException{lines(value,9,13,normal,MUTED);y-=8;}
        void heading(String value)throws IOException{
            ensure(50);stream.setNonStrokingColor(LIGHT);stream.addRect(36,y-7,523,22);stream.fill();
            text(value,44,y,12,bold,GREEN);y-=28;
        }
        void salesRow(String kind,String current,String last,boolean header)throws IOException{
            float[] positions={44,230,392};var cells=List.of(kind,current,last);
            var font=header?bold:normal;var columns=new ArrayList<List<String>>();int max=1;
            for(int i=0;i<cells.size();i++){var list=wrap(cells.get(i),10,(i==0?180:158),font);columns.add(list);max=Math.max(max,list.size());}
            float height=max*14+12;ensure(height);
            if(header){stream.setNonStrokingColor(LIGHT);stream.addRect(36,y+8-height,523,height);stream.fill();}
            for(int i=0;i<3;i++){for(int row=0;row<columns.get(i).size();row++)
                text(columns.get(i).get(row),positions[i],y-row*14,10,font,header?GREEN:INK);}
            stream.setStrokingColor(DIVIDER);stream.moveTo(36,y-height+8);stream.lineTo(559,y-height+8);stream.stroke();y-=height;
        }
    }
}
