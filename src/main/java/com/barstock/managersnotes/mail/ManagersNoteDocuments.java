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
import java.text.NumberFormat;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Server-generated PDF and data-only email projection from the same authorized snapshot. */
final class ManagersNoteDocuments {
    record Sales(String state,BigDecimal todayFood,BigDecimal todayTotal,BigDecimal priorFood,BigDecimal priorTotal,
                 LocalDate priorDate,Instant updatedAt,Integer pendingChecks,Integer carriedChecks,
                 Integer missingChecks,Integer duplicateChecks,Integer historicalPending,Integer unknownCategories,
                 boolean approvedEmpty,boolean approvedPriorEmpty) {}
    record Snapshot(ManagersNoteView report,Sales sales){}
    record Metric(String current,String prior,String delta,String percent,String tone){}
    record Note(String text,String attribution){}
    record Section(String title,String responsible,List<Note> notes){}
    record Task(String label,boolean completed,String attribution){}
    record Presentation(String state,String toastState,String updated,String priorDate,Metric total,Metric food,
                        String pending,List<String> diagnostics,List<Section> sections,List<Task> closing,String finalized){}
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd/MM/uuuu",Locale.ROOT);
    private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm",Locale.ROOT).withZone(BusinessCalendar.ZONE);
    private static final Color BG=new Color(244,246,248),INK=new Color(21,34,56),MUTED=new Color(78,93,110),
        GREEN=new Color(0,127,99),TEAL=new Color(16,170,132),LIGHT=new Color(229,247,241),
        LINE=new Color(218,225,230),RED=new Color(176,42,55),RED_LIGHT=new Color(253,238,240),
        NEUTRAL=new Color(237,241,245),AMBER=new Color(145,84,12),AMBER_LIGHT=new Color(255,244,222);
    static String label(LocalDate date){return DATE.format(date);}
    static String filename(LocalDate date){return "Managers-Notes-"+date+".pdf";}
    static String subject(String location,LocalDate date,String ref){
        return location+" — Managers Notes | "+label(date)+" [Report #"+ref+"]";
    }
    static String subjectPreview(String location,LocalDate date){return location+" — Managers Notes | "+label(date);}
    static Presentation present(Snapshot data){
        var r=data.report();var s=data.sales();
        List<String> diagnostics=new ArrayList<>(List.of("Carried: "+number(s.carriedChecks()),"Missing: "+number(s.missingChecks()),
            "Duplicates excluded: "+number(s.duplicateChecks()),"Unknown categories: "+number(s.unknownCategories()),
            "Prior-date pending: "+number(s.historicalPending())));
        if(s.approvedEmpty())diagnostics.add("No orders for selected date confirmed by an administrator.");
        if(s.approvedPriorEmpty())diagnostics.add("No orders for comparison date confirmed by an administrator.");
        var sections=r.sections().stream().map(section->new Section(title(section.key()),shown(section.responsible()),
            section.notes().stream().map(note->new Note(note.text(),"Initials: "+shown(note.initials())+" | "+shown(note.author())+" | "+time(note.updatedAt()))).toList())).toList();
        var closing=r.checklist().stream().filter(c->"CLOSING".equals(c.category())).map(c->new Task(c.label(),c.completed(),attribution(c)))
            .sorted(Comparator.comparing(Task::completed).reversed()).toList();
        return new Presentation(r.state(),s.state(),time(s.updatedAt()),label(s.priorDate()),metric(s.todayTotal(),s.priorTotal()),
            metric(s.todayFood(),s.priorFood()),number(s.pendingChecks()),List.copyOf(diagnostics),sections,closing,
            r.finalizedAt()==null?"—":time(r.finalizedAt())+" | "+shown(r.finalizedBy()));
    }
    private static String attribution(ManagersNoteView.ChecklistView c){
        if(!c.completed())return "";
        return c.managerId()!=null?"Initials: "+shown(c.managerInitials())+" | Manager: "+shown(c.managerName())+
            " | Recorded by: "+shown(c.author())+" | "+time(c.completedAt()):"Initials: "+shown(c.initials())+" | "+shown(c.author())+" | "+time(c.completedAt());
    }
    private static String time(Instant instant){return instant==null?"—":TIME.format(instant);}
    private static String shown(String value){return value==null||value.isBlank()?"—":value;}
    private static String number(Integer value){return value==null?"—":value.toString();}
    private static String money(BigDecimal value){
        if(value==null)return "—";
        var fmt=NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IE"));
        fmt.setMinimumFractionDigits(2);fmt.setMaximumFractionDigits(2);fmt.setRoundingMode(RoundingMode.HALF_UP);
        return (value.signum()<0?"-":"")+"€"+fmt.format(value.abs());
    }
    static Metric metric(BigDecimal current,BigDecimal prior){
        BigDecimal delta=current==null||prior==null?null:current.subtract(prior);
        int sign=delta==null?0:delta.signum();
        // Compare against the magnitude of the baseline so percentage direction agrees with the euro variance.
        BigDecimal pct=delta==null||prior.signum()==0?null:delta.multiply(BigDecimal.valueOf(100)).divide(prior.abs(),2,RoundingMode.HALF_UP);
        return new Metric(money(current),money(prior),(sign>0?"+":"")+money(delta),
            pct==null?"—":(sign>0?"+":sign<0?"-":"")+pct.abs().toPlainString()+"%",
            sign>0?"positive":sign<0?"negative":"neutral");
    }
    private static String title(String key){
        return switch(key==null?"":key.toUpperCase(Locale.ROOT)){
            case "OPENING" -> "Opening";case "CLOSING" -> "Closing";case "KITCHEN" -> "Kitchen";
            default -> key==null?"Other":key.replace('_',' ');
        };
    }

    static byte[] create(Snapshot data){
        try(PDDocument doc=new PDDocument();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            var p=present(data);
            var pages=new Pages(doc,data.report().locationName(),data.report().date(),p);
            pages.render();
            pages.close();doc.save(out);
            if(out.size()>1_500_000)throw new ResponseStatusException(HttpStatus.CONFLICT,"El PDF supera el tamaño permitido. Revisa las notas antes de enviar.");
            return out.toByteArray();
        }catch(IOException ex){throw new IllegalStateException("Cannot create report PDF",ex);}
    }

    private record Line(String value,float size,float leading,boolean bold,Color color){}
    private record Row(List<Line> lines,String chip){}
    private record Card(String number,String title,List<Line> subtitle,List<Row> rows,Float progress){}
    private static class Cursor {
        final List<Card> cards;int card,row,line;
        Cursor(List<Card> cards){this.cards=cards;}
        boolean done(){return card>=cards.size();}
    }
    private record Fragment(Row row,int from,int to){}
    private static class Pages {
        private static final float M=28,W=539,GAP=10,LEFT=298,RIGHT=W-LEFT-GAP,BOTTOM=48;
        private final PDDocument doc;
        private final String location;
        private final LocalDate day;
        private final Presentation p;
        private final PDFont normal=new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        private final PDFont bold=new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        private PDPageContentStream stream;
        private int page;
        private boolean fallback;
        Pages(PDDocument d,String location,LocalDate day,Presentation p){
            this.doc=d;this.location=location;this.day=day;this.p=p;
        }
        void close()throws IOException{if(stream!=null)stream.close();}
        float nextPage()throws IOException{
            close();PDPage sheet=new PDPage(PDRectangle.A4);doc.addPage(sheet);page++;
            stream=new PDPageContentStream(doc,sheet);
            fill(0,0,595.3f,842,BG);
            fill(0,838,595.3f,4,TEAL);
            float top=812;
            text("BARSTOCK / DAILY OPERATIONS",M,top,18,bold,INK);
            text("MANAGERS NOTES",M,top-23,10,bold,GREEN);
            float at=top-45;
            for(String line:wrap(location,16,312,bold)){text(line,M,at,16,bold,INK);at-=18;}
            boolean finalReport="FINALIZED".equals(p.state());
            chip(finalReport?"FINALIZED":"DRAFT - NOT FINAL",M,at-2,finalReport?LIGHT:AMBER_LIGHT,finalReport?GREEN:AMBER,8.5f);
            float bx=366;
            badge("BUSINESS DATE",label(day),bx,top+9,201,30);
            badge("LAST UPDATE",p.updated(),bx,top-27,201,30);
            Color fg="FINAL".equals(p.toastState())?GREEN:"PROVISIONAL".equals(p.toastState())?AMBER:MUTED;
            Color bg="FINAL".equals(p.toastState())?LIGHT:"PROVISIONAL".equals(p.toastState())?AMBER_LIGHT:NEUTRAL;
            chip("TOAST: "+p.toastState(),bx,top-77,bg,fg,8.5f);
            float y=Math.min(at-24,top-92);
            text("BarStock  •  "+label(day),M,25,8,normal,MUTED);
            String footer="Page "+page;
            text(footer,M+W-width(footer,8,normal),25,8,normal,MUTED);
            rule(M,M+W,39);
            return y;
        }
        void render()throws IOException{
            float y=nextPage();y=kpis(y);
            var notes=notesCards(LEFT);
            var checks=closingCard(RIGHT);
            var left=new Cursor(notes);var right=new Cursor(List.of(checks));
            while(!left.done()||!right.done()){
                String before=left.card+":"+left.row+":"+left.line+"|"+right.card+":"+right.row+":"+right.line;
                flow(left,M,LEFT,y);
                flow(right,M+LEFT+GAP,RIGHT,y);
                if(left.done()&&right.done())break;
                String after=left.card+":"+left.row+":"+left.line+"|"+right.card+":"+right.row+":"+right.line;
                // Fresh pages always have capacity. A guard prevents runaway blank pages on malformed historical content.
                if(page>1&&before.equals(after))throw new IOException("Report card cannot fit a page");
                y=nextPage();
            }
            if(fallback){
                String notice="Unsupported glyphs are printed as [U+codepoint] to preserve their identity.";
                // A fixed footer notice is printed only once and never overlaps the dynamic cards.
                text(notice,M,14,7,normal,MUTED);
            }
        }
        float kpis(float top)throws IOException{
            float width=(W-2*GAP)/3, h=151;
            var diagnosticLines=new ArrayList<Line>();
            for(String s:p.diagnostics())diagnosticLines.addAll(lines(s,8,10,false,MUTED,width-22));
            h=Math.max(h,55+height(diagnosticLines)+12);
            metricCard("TOTAL SALES","Total variance",p.total(),M,top,width,h);
            metricCard("FOOD SALES","Food variance",p.food(),M+width+GAP,top,width,h);
            float x=M+2*(width+GAP);
            rounded(x,top-h,width,h,9,Color.WHITE,LINE);
            text("CHECKS PENDING",x+11,top-19,9,bold,MUTED);
            amount(p.pending(),x+11,top-43,width-22,22,INK);
            float yy=top-61;for(Line l:diagnosticLines){text(l.value(),x+11,yy,l.size(),normal,l.color());yy-=l.leading();}
            return top-h-12;
        }
        void metricCard(String title,String variance,Metric m,float x,float top,float w,float h)throws IOException{
            rounded(x,top-h,w,h,9,Color.WHITE,LINE);
            text(title,x+11,top-19,9,bold,MUTED);
            amount(m.current(),x+11,top-43,w-22,22,INK);
            text("Prior • "+p.priorDate(),x+11,top-60,8,normal,MUTED);
            amount(m.prior(),x+11,top-77,w-22,13,INK);
            var tones=color(m.tone());float bottom=top-h+11;
            rounded(x+10,bottom,w-20,48,6,tones[1],null);
            text(variance,x+17,bottom+34,8,bold,tones[0]);
            amount(m.delta(),x+17,bottom+17,w-34,14,tones[0]);
            // Percentage gets its own line so even very large exact money values remain legible.
            amount(m.percent(),x+17,bottom+5,w-34,8.5f,tones[0]);
        }
        private Color[] color(String tone){
            return switch(tone){case "positive" -> new Color[]{GREEN,LIGHT};case "negative" -> new Color[]{RED,RED_LIGHT};default -> new Color[]{INK,NEUTRAL};};
        }
        void amount(String value,float x,float y,float max,float desired,Color c)throws IOException{
            // Separate the Euro glyph from following digits to avoid Standard14 glyph-bearing collisions in viewers.
            String s=safe(value.replace("€","€ "),bold);float size=Math.min(desired,max/Math.max(1,width(s,1,bold)));
            text(s,x,y,size,bold,c);
        }
        void badge(String name,String value,float x,float top,float w,float h)throws IOException{
            rounded(x,top-h,w,h,6,Color.WHITE,LINE);
            text(name,x+9,top-10,7,bold,MUTED);text(value,x+9,top-23,10,bold,INK);
        }
        List<Card> notesCards(float width)throws IOException{
            List<Card> cards=new ArrayList<>();int n=2;
            for(Section s:p.sections()){
                var subtitle=lines("Responsible: "+s.responsible(),9,12,false,MUTED,width-24);
                List<Row> rows=new ArrayList<>();
                if(s.notes().isEmpty())rows.add(new Row(lines("No notes recorded.",9.5f,13,false,MUTED,width-24),null));
                for(Note note:s.notes()){
                    var ls=new ArrayList<>(lines(note.text(),10,13,false,INK,width-24));
                    ls.addAll(lines(note.attribution(),8,11,false,MUTED,width-24));
                    rows.add(new Row(ls,null));
                }
                cards.add(new Card(String.format(Locale.ROOT,"%02d",n++),s.title(),subtitle,rows,null));
            }
            return cards;
        }
        Card closingCard(float width)throws IOException{
            int total=p.closing().size(),done=(int)p.closing().stream().filter(Task::completed).count();
            int percent=total==0?0:Math.round(100f*done/total);
            var sub=lines(done+" of "+total+" completed • "+percent+"%",9,12,true,MUTED,width-24);
            List<Row> rows=new ArrayList<>();int n=1;
            for(Task task:p.closing()){
                var ls=new ArrayList<>(lines(n+++". "+task.label(),9,12,true,INK,width-85));
                if(task.completed())ls.addAll(lines(task.attribution(),7.7f,10,false,MUTED,width-24));
                rows.add(new Row(ls,task.completed()?"COMPLETE":"PENDING"));
            }
            if(rows.isEmpty())rows.add(new Row(lines("No closing tasks recorded.",9,12,false,MUTED,width-24),null));
            if(!"—".equals(p.finalized()))rows.add(new Row(lines("Finalized: "+p.finalized(),8,10,false,MUTED,width-24),null));
            return new Card("05","Closing Check List",sub,rows,total==0?0f:done/(float)total);
        }
        // Each column progresses independently. A card is rendered only with at least one row line;
        // whole ordinary rows move together, while an unusually long note can continue with its title.
        void flow(Cursor c,float x,float w,float top)throws IOException{
            float y=top;
            while(!c.done()){
                Card card=c.cards.get(c.card);boolean continuation=c.row>0||c.line>0;
                float head=33+height(card.subtitle())+(card.progress()!=null?14:0), available=y-BOTTOM-head-12;
                if(available<15)break;
                List<Fragment> fragments=new ArrayList<>();
                float used=0;int row=c.row,line=c.line;
                while(row<card.rows().size()){
                    Row r=card.rows().get(row);float rest=height(r.lines().subList(line,r.lines().size()))+7;
                    float room=available-used;
                    // If the whole row fits on a subsequent fresh page, preserve it as a block.
                    if(rest>room&&rest<500&&page==1&&fragments.isEmpty())break;
                    if(rest>room&&rest<500&&!fragments.isEmpty())break;
                    int from=line;
                    while(line<r.lines().size()&&used+r.lines().get(line).leading()+7<=available){used+=r.lines().get(line).leading();line++;}
                    if(from==line)break;
                    fragments.add(new Fragment(r,from,line));used+=7;
                    if(line==r.lines().size()){row++;line=0;}else break;
                }
                if(fragments.isEmpty())break;
                float h=head+used+12;
                rounded(x,y-h,w,h,8,Color.WHITE,LINE);
                float at=y-20;
                if(!card.number().isEmpty()){
                    chip(card.number(),x+11,at-4,LIGHT,GREEN,9);
                    text(card.title()+(continuation?" (continued)":""),x+39,at,12,bold,INK);
                }else text(card.title(),x+12,at,12,bold,INK);
                at-=18;
                for(Line l:card.subtitle()){text(l.value(),x+12,at,l.size(),l.bold()?bold:normal,l.color());at-=l.leading();}
                if(card.progress()!=null){
                    rounded(x+12,at-3,w-24,6,3,NEUTRAL,null);
                    if(card.progress()>0)rounded(x+12,at-3,(w-24)*card.progress(),6,3,TEAL,null);
                    at-=14;
                }
                for(Fragment f:fragments){
                    if(f.from()==0&&f.row().chip()!=null){
                        boolean done="COMPLETE".equals(f.row().chip());String status=f.row().chip();
                        float cw=width(status,7,bold)+12;
                        chip(status,x+w-12-cw,at-4,done?LIGHT:AMBER_LIGHT,done?GREEN:AMBER,7);
                    }
                    for(int i=f.from();i<f.to();i++){
                        Line l=f.row().lines().get(i);text(l.value(),x+12,at,l.size(),l.bold()?bold:normal,l.color());at-=l.leading();
                    }
                    at-=7;
                    if(f!=fragments.get(fragments.size()-1))rule(x+12,x+w-12,at+12);
                }
                c.row=row;c.line=line;y-=h+10;
                if(row==card.rows().size()){c.card++;c.row=0;c.line=0;}else break;
            }
        }
        private float height(List<Line> lines){float h=0;for(Line l:lines)h+=l.leading();return h;}
        List<Line> lines(String s,float size,float leading,boolean strong,Color color,float w)throws IOException{
            return wrap(s,size,w,strong?bold:normal).stream().map(l->new Line(l,size,leading,strong,color)).toList();
        }
        void fill(float x,float y,float w,float h,Color c)throws IOException{
            stream.setNonStrokingColor(c);stream.addRect(x,y,w,h);stream.fill();
        }
        void rounded(float x,float y,float w,float h,float r,Color fill,Color stroke)throws IOException{
            r=Math.min(r,Math.min(w,h)/2);float k=r*.55228475f;
            stream.setNonStrokingColor(fill);if(stroke!=null){stream.setStrokingColor(stroke);stream.setLineWidth(.65f);}
            stream.moveTo(x+r,y);stream.lineTo(x+w-r,y);stream.curveTo(x+w-r+k,y,x+w,y+r-k,x+w,y+r);
            stream.lineTo(x+w,y+h-r);stream.curveTo(x+w,y+h-r+k,x+w-r+k,y+h,x+w-r,y+h);
            stream.lineTo(x+r,y+h);stream.curveTo(x+r-k,y+h,x,y+h-r+k,x,y+h-r);
            stream.lineTo(x,y+r);stream.curveTo(x,y+r-k,x+r-k,y,x+r,y);stream.closePath();
            if(stroke==null)stream.fill();else stream.fillAndStroke();
        }
        void chip(String value,float x,float y,Color bg,Color fg,float size)throws IOException{
            rounded(x,y,width(value,size,bold)+12,size+8,5,bg,null);text(value,x+6,y+4,size,bold,fg);
        }
        void rule(float left,float right,float at)throws IOException{
            stream.setStrokingColor(LINE);stream.setLineWidth(.6f);stream.moveTo(left,at);stream.lineTo(right,at);stream.stroke();
        }
        void text(String value,float x,float y,float size,PDFont font,Color color)throws IOException{
            stream.setNonStrokingColor(color);stream.beginText();stream.setFont(font,size);
            stream.newLineAtOffset(x,y);stream.showText(safe(value,font));stream.endText();
        }
        // Standard14 fonts are self-contained. Unsupported glyphs stay visible as codepoints.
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
            var output=new ArrayList<String>();
            for(String raw:shown(value).split("\\R",-1)){
                String safe=safe(raw,font);if(safe.isEmpty()){output.add("");continue;}
                StringBuilder line=new StringBuilder();int lastSpace=-1;
                for(int offset=0;offset<safe.length();){
                    int cp=safe.codePointAt(offset);String c=new String(Character.toChars(cp));offset+=Character.charCount(cp);
                    if(line.length()>0&&width(line+c,size,font)>max){
                        if(lastSpace>0){output.add(line.substring(0,lastSpace));String rest=line.substring(lastSpace+1);line.setLength(0);line.append(rest);}
                        else {output.add(line.toString());line.setLength(0);}
                        lastSpace=line.lastIndexOf(" ");
                    }
                    if(c.equals(" "))lastSpace=line.length();
                    line.append(c);
                }
                output.add(line.toString());
            }
            return output;
        }
    }
}
