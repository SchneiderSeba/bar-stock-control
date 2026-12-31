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
        LIGHT=new Color(231,245,237),DIVIDER=new Color(213,224,218),
        RED=new Color(168,35,47),RED_LIGHT=new Color(253,238,240),
        NEUTRAL=new Color(242,245,243),AMBER=new Color(145,84,12),AMBER_LIGHT=new Color(255,244,222);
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
            pages.heading("01   Sales summary");
            pages.salesState(sales.state(),time(sales.updatedAt()));
            pages.salesRow("Net sales",label(report.date()),label(sales.priorDate()),true);
            pages.salesRow("Food",money(sales.todayFood()),money(sales.priorFood()),false);
            pages.salesRow("Total",money(sales.todayTotal()),money(sales.priorTotal()),false);
            BigDecimal change=sales.todayTotal()!=null&&sales.priorTotal()!=null
                ?sales.todayTotal().subtract(sales.priorTotal()):null;
            pages.variance(change);
            if(sales.pendingChecks()!=null||sales.carriedChecks()!=null)
                pages.small("Checks pending: "+number(sales.pendingChecks())+"  |  Carried from earlier dates: "+number(sales.carriedChecks()));
            if(sales.missingChecks()!=null||sales.duplicateChecks()!=null||sales.historicalPending()!=null||sales.unknownCategories()!=null)
                pages.small("Missing checks: "+number(sales.missingChecks())+"  |  Duplicates excluded: "+number(sales.duplicateChecks())+
                    "  |  Prior-date pending: "+number(sales.historicalPending())+"  |  Unknown categories: "+number(sales.unknownCategories()));
            if(sales.approvedEmpty())pages.small("No orders for selected date confirmed by an administrator.");
            if(sales.approvedPriorEmpty())pages.small("No orders for comparison date confirmed by an administrator.");
            int sectionNumber=2;
            for(var section:report.sections()){
                pages.sectionHeading(String.format(Locale.ROOT,"%02d   %s",sectionNumber++,title(section.key())),section.responsible(),
                    section.notes().isEmpty()?null:section.notes().get(0));
                if(section.notes().isEmpty())pages.paragraph("No notes recorded.");
                for(var note:section.notes()){
                    pages.note(note.text(),"Initials: "+shown(note.initials())+"  |  "+shown(note.author())+"  |  "+time(note.updatedAt()));
                }
            }
            // Operational daily tasks remain in the app, but only the closing checklist is printed.
            var closing=report.checklist().stream().filter(c->"CLOSING".equals(c.category())).toList();
            pages.closingHeading(String.format(Locale.ROOT,"%02d   Closing Check List",sectionNumber),closing);
            for(var check:closing)pages.check(check.label(),check.completed(),attribution(check));
            if(report.finalizedAt()!=null)pages.small("Finalized: "+time(report.finalizedAt())+"  |  "+shown(report.finalizedBy()));
            if(pages.fallback)pages.small("Unsupported glyphs are printed as [U+codepoint] to preserve their identity.");
            pages.close();doc.save(out);
            if(out.size()>1_500_000)throw new ResponseStatusException(HttpStatus.CONFLICT,"El PDF supera el tamaño permitido. Revisa las notas antes de enviar.");
            return out.toByteArray();
        }catch(IOException ex){throw new IllegalStateException("Cannot create report PDF",ex);}
    }
    private static String attribution(ManagersNoteView.ChecklistView check){
        if(!check.completed())return null;
        if(check.managerId()!=null)return "Initials: "+shown(check.managerInitials())+"  |  Manager: "+shown(check.managerName())+
            "  |  Recorded by: "+shown(check.author())+"  |  "+time(check.completedAt());
        return "Initials: "+shown(check.initials())+"  |  "+shown(check.author())+"  |  "+time(check.completedAt());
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
            // Print-friendly header: an economical green accent rather than a full ink-heavy banner.
            var brand=wrap(location,19,499,bold);float top=806;
            fill(36,top-4,523,4,GREEN);
            text("BARSTOCK   /   DAILY OPERATIONS",36,top-20,9,bold,GREEN);
            text("Managers Notes",36,top-48,23,bold,INK);
            float at=top-76;for(String line:brand){text(line,36,at,19,bold,INK);at-=23;}
            boolean finalReport="FINALIZED".equals(state);
            y=at+2;
            fill(36,y-6,finalReport?90:126,21,finalReport?LIGHT:AMBER_LIGHT);
            text(finalReport?"FINALIZED":"DRAFT - NOT FINAL",44,y+2,9,bold,finalReport?GREEN:AMBER);
            text("Business date  "+label(day),183,y+2,10,normal,MUTED);
            y-=32;
            rule(36,559,45);
            text("BarStock   •   "+label(day),36,28,8,normal,MUTED);
            text("Page "+page,559-width("Page "+page,8,normal),28,8,normal,MUTED);
        }
        void ensure(float height)throws IOException{if(y-height<60)nextPage();}
        void fill(float x,float bottom,float width,float height,Color color)throws IOException{
            stream.setNonStrokingColor(color);stream.addRect(x,bottom,width,height);stream.fill();
        }
        void rule(float left,float right,float at)throws IOException{
            stream.setStrokingColor(DIVIDER);stream.setLineWidth(.6f);stream.moveTo(left,at);stream.lineTo(right,at);stream.stroke();
        }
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
            ensure(74);y-=7;
            fill(36,y-7,523,26,LIGHT);fill(36,y-7,3,26,GREEN);
            text(value,47,y+1,12,bold,GREEN);y-=28;
        }
        void sectionHeading(String value,String responsible,ManagersNoteView.NoteView first)throws IOException{
            // Reserve room for the first ordinary note, preventing an orphan section title/owner.
            // A long note still flows normally across pages, with its first lines beside the title.
            String owner="Responsible: "+shown(responsible);
            float needed=35+wrap(owner,9,523,normal).size()*13+8+24;
            if(first!=null){
                float noteHeight=wrap(first.text(),10,523,normal).size()*14+
                    wrap("Initials: "+shown(first.initials())+"  |  "+shown(first.author())+"  |  "+time(first.updatedAt()),9,523,normal).size()*13+18;
                needed+=noteHeight<=500?noteHeight:28;
            }
            ensure(Math.min(needed,560));heading(value);small(owner);
        }
        void salesState(String state,String updated)throws IOException{
            ensure(42);
            Color fg="FINAL".equals(state)?GREEN:"PROVISIONAL".equals(state)?AMBER:MUTED;
            Color bg="FINAL".equals(state)?LIGHT:"PROVISIONAL".equals(state)?AMBER_LIGHT:NEUTRAL;
            String value="Toast snapshot: "+state;
            fill(36,y-6,width(value,9,bold)+16,20,bg);
            text(value,44,y+1,9,bold,fg);text("Last update: "+updated,220,y+1,9,normal,MUTED);y-=30;
        }
        void variance(BigDecimal delta)throws IOException{
            ensure(59);
            int sign=delta==null?0:delta.signum();
            Color fg=sign>0?GREEN:sign<0?RED:INK;
            Color bg=sign>0?LIGHT:sign<0?RED_LIGHT:NEUTRAL;
            String value=(sign>0?"+":"")+money(delta);
            fill(36,y-38,523,44,bg);
            fill(36,y-38,3,44,fg);
            text("Total variance",48,y-10,11,bold,INK);
            text("Current date minus prior date",48,y-26,9,normal,MUTED);
            text(value,547-width(value,17,bold),y-17,17,bold,fg);
            y-=53;
        }
        void note(String value,String attribution)throws IOException{
            var body=wrap(value,10,523,normal);var meta=wrap(attribution,9,523,normal);
            // Keep normal-sized notes and their attribution together; very long notes still flow.
            float height=body.size()*14+meta.size()*13+18;
            if(height<=500)ensure(height);
            paragraph(value);small(attribution);rule(36,559,y+3);y-=6;
        }
        void closingHeading(String value,List<ManagersNoteView.ChecklistView> closing)throws IOException{
            // The count and first complete checklist row must stay with their section title.
            float needed=35+21;
            if(!closing.isEmpty()){
                var first=closing.get(0);String meta=attribution(first);
                needed+=wrap(first.label(),10,365,bold).size()*14+(meta==null?0:wrap(meta,9,499,normal).size()*13)+16;
            }
            ensure(needed);heading(value);
            small(closing.stream().filter(ManagersNoteView.ChecklistView::completed).count()+" of "+closing.size()+" completed");
        }
        void check(String label,boolean completed,String attribution)throws IOException{
            var titles=wrap(label,10,365,bold);
            var meta=attribution==null?List.<String>of():wrap(attribution,9,499,normal);
            float height=titles.size()*14+meta.size()*13+16;
            if(y-height<60){nextPage();heading("Closing Check List (continued)");}
            fill(36,y+10-height,523,height-3,completed?LIGHT:NEUTRAL);
            float baseline=y-3;
            for(String line:titles){text(line,48,baseline,10,bold,INK);baseline-=14;}
            y-=titles.size()*14;
            String status=completed?"COMPLETE":"PENDING";
            text(status,547-width(status,9,bold),y+titles.size()*14-3,9,bold,completed?GREEN:MUTED);
            for(String line:meta){text(line,48,baseline,9,normal,MUTED);baseline-=13;y-=13;}
            y-=16;
        }
        void salesRow(String kind,String current,String last,boolean header)throws IOException{
            float[] positions={44,230,392};var cells=List.of(kind,current,last);
            var font=header?bold:normal;var columns=new ArrayList<List<String>>();int max=1;
            for(int i=0;i<cells.size();i++){var list=wrap(cells.get(i),10,(i==0?180:158),font);columns.add(list);max=Math.max(max,list.size());}
            float height=max*14+12;ensure(height);
            if(header){stream.setNonStrokingColor(LIGHT);stream.addRect(36,y+8-height,523,height);stream.fill();}
            for(int i=0;i<3;i++){for(int row=0;row<columns.get(i).size();row++)
                text(columns.get(i).get(row),positions[i],y-4-row*14,10,font,header?GREEN:INK);}
            rule(36,559,y-height+8);y-=height;
        }
    }
}
