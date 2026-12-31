package com.barstock.managersnotes.mail;

import com.barstock.managersnotes.ManagersNoteView;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.math.BigDecimal;
import java.nio.file.*;
import org.apache.pdfbox.rendering.PDFRenderer;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.barstock.managersnotes.mail.ManagersNoteDocuments.*;

class ManagersNoteDocumentsTests {
    @Test void varianceUsesActualSignAndPrintColorsAndOmitsDailyTasks()throws Exception{
        var day=LocalDate.of(2026,12,30);var now=Instant.parse("2026-12-31T00:00:00Z");
        var note=new ManagersNoteView.NoteView(UUID.randomUUID().toString(),"Fictional venue note. Team completed preparations.","Example Manager","EM",now);
        var report=new ManagersNoteView(5L,2L,"Synthetic Location",day,2,"FINALIZED",
            List.of(new ManagersNoteView.SectionView("OPENING","Example Manager",List.of(note)),
                new ManagersNoteView.SectionView("CLOSING","Example Manager",List.of()),
                new ManagersNoteView.SectionView("KITCHEN","Example Chef",List.of())),
            List.of(new ManagersNoteView.ChecklistView("OPENING_WALK","Daily-only unprinted task","DAILY",true,"Example Manager","EM",now),
                new ManagersNoteView.ChecklistView("CASH_BAGGED","Aprobation of Daily Hs","CLOSING",false,null,null,null)), "Example Manager",now);
        var amounts=new BigDecimal[]{new BigDecimal("125.75"),new BigDecimal("89.25"),new BigDecimal("100.00"),null};
        var expected=new String[]{"+€25.75","-€10.75","€0.00","—"};
        var colors=new java.awt.Color[]{new java.awt.Color(229,247,241),new java.awt.Color(253,238,240),
            new java.awt.Color(237,241,245),new java.awt.Color(237,241,245)};
        for(int i=0;i<amounts.length;i++){
            var sales=new Sales(i==3?"UNAVAILABLE":i==2?"PROVISIONAL":"FINAL",amounts[i],amounts[i],new BigDecimal("80.00"),new BigDecimal("100.00"),
                day.minusWeeks(52),now,0,0,0,0,0,0,false,false);
            var bytes=create(new Snapshot(report,sales));
            try(var pdf=Loader.loadPDF(bytes)){
                String content=new PDFTextStripper().getText(pdf);
                assertTrue(content.contains("Total variance"));
                assertTrue(content.replaceAll("€\\s+","€").contains(expected[i]));
                assertEquals(1,pdf.getNumberOfPages(),"Short report fits one A4");
                assertTrue(content.contains("Aprobation of Daily Hs"));
                assertFalse(content.contains("Daily-only unprinted task"));
                assertFalse(content.contains("Daily manager checklist"));
                var img=new PDFRenderer(pdf).renderImageWithDPI(0,72);
                // The variance card is the only broad rectangle with this fill in its vertical band.
                // Sample its right-side interior, away from text, using a count rather than antialias edges.
                int matches=0;for(int y=180;y<365;y++)for(int x=38;x<170;x++){
                    if((img.getRGB(x,y)&0xffffff)==(colors[i].getRGB()&0xffffff))matches++;
                }
                assertTrue(matches>900,"variance band should contain expected print fill, case "+i+", pixels "+matches);
                String sample=System.getProperty("managers.pdf.samples");
                if(sample!=null){Path folder=Path.of(sample);Files.createDirectories(folder);Files.write(folder.resolve("variance-"+i+".pdf"),bytes);}
            }
        }
    }
    @Test void completeClosingChecklistContinuesWithAnExplicitHeading()throws Exception{
        var day=LocalDate.of(2026,12,30);var now=Instant.parse("2026-12-31T00:00:00Z");
        var note=new ManagersNoteView.NoteView(UUID.randomUUID().toString(),"Fictional operations note. ".repeat(40),"Example Manager","EM",now);
        var tasks=List.of("Tills counted","Safe counted","Credit card tip sheet filled","Cash tip sheet filled","Weekly lodgement sheet filled","Aprobation of Daily Hs");
        var checklist=tasks.stream().map(t->new ManagersNoteView.ChecklistView(t,t,"CLOSING",true,"Example Recorder","ER",now,12L,"Example Manager","EM",9L)).toList();
        var report=new ManagersNoteView(5L,2L,"Synthetic Location",day,2,"FINALIZED",
            List.of(new ManagersNoteView.SectionView("OPENING","Example Manager",List.of(note)),
                new ManagersNoteView.SectionView("CLOSING","Example Manager",List.of(note)),
                new ManagersNoteView.SectionView("KITCHEN","Example Chef",List.of(note))),checklist,"Example Manager",now);
        var sales=new Sales("FINAL",new BigDecimal("125.75"),new BigDecimal("600.25"),new BigDecimal("100.00"),new BigDecimal("620.75"),
            day.minusWeeks(52),now,0,1,0,0,0,0,false,false);
        byte[] bytes=create(new Snapshot(report,sales));
        try(var pdf=Loader.loadPDF(bytes)){
            assertTrue(pdf.getNumberOfPages()>1);
            String content=new PDFTextStripper().getText(pdf);
            for(String task:tasks)assertTrue(content.contains(task),task);
            assertTrue(content.contains("Closing Check List"));
            assertTrue(content.contains("6 of 6 completed"));
            assertTrue(content.contains("Kitchen"));
            assertTrue(content.contains("Fictional operations note."));
            for(int i=1;i<=pdf.getNumberOfPages();i++){
                var onePage=new PDFTextStripper();onePage.setStartPage(i);onePage.setEndPage(i);
                String pageText=onePage.getText(pdf);
                if(pageText.contains("6 of 6 completed"))assertTrue(pageText.contains("Tills counted"),"Closing heading must accompany first row");
            }
        }
        String sample=System.getProperty("managers.pdf.samples");
        if(sample!=null){Path folder=Path.of(sample);Files.createDirectories(folder);Files.write(folder.resolve("multipage.pdf"),bytes);}
    }
    @Test void completeShortReportFitsOnePageAndUsesExactDeltaPercent()throws Exception{
        var day=LocalDate.of(2026,12,30);var now=Instant.parse("2026-12-31T00:00:00Z");
        var note=new ManagersNoteView.NoteView(UUID.randomUUID().toString(),"Fictional operations note.","Example Manager","EM",now);
        var tasks=List.of("Tills counted","Safe counted","Credit card tip sheet filled","Cash tip sheet filled","Weekly lodgement sheet filled","Aprobation of Daily Hs");
        var checklist=tasks.stream().map(t->new ManagersNoteView.ChecklistView(t,t,"CLOSING",!t.equals(tasks.get(5)),"Example Recorder","ER",now,12L,"Example Manager","EM",9L)).toList();
        var report=new ManagersNoteView(5L,2L,"Synthetic Location",day,2,"FINALIZED",
            List.of(new ManagersNoteView.SectionView("OPENING","Example Manager",List.of(note)),
                new ManagersNoteView.SectionView("CLOSING","Example Manager",List.of(note)),
                new ManagersNoteView.SectionView("KITCHEN","Example Chef",List.of(note))),checklist,"Example Manager",now);
        var sales=new Sales("FINAL",new BigDecimal("125.75"),new BigDecimal("600.25"),new BigDecimal("100.00"),new BigDecimal("620.75"),day.minusWeeks(52),now,0,1,0,0,0,0,false,false);
        var snapshot=new Snapshot(report,sales);var p=present(snapshot);byte[] bytes=create(snapshot);
        assertEquals("-€20.50",p.total().delta());assertEquals("-3.30%",p.total().percent());
        assertEquals("—",metric(BigDecimal.ONE,BigDecimal.ZERO).percent());
        assertEquals("—",metric(null,BigDecimal.ONE).percent());
        assertEquals("+25.00%",metric(new BigDecimal("5.00"),new BigDecimal("4.00")).percent());
        assertEquals("0.00%",metric(BigDecimal.ONE,BigDecimal.ONE).percent());
        assertEquals("-25.00%",metric(new BigDecimal("-5.00"),new BigDecimal("-4.00")).percent());
        try(var pdf=Loader.loadPDF(bytes)){
            assertEquals(1,pdf.getNumberOfPages());String content=new PDFTextStripper().getText(pdf);
            for(String task:tasks)assertTrue(content.contains(task),task);
            assertTrue(content.contains("Opening"));assertTrue(content.contains("Closing"));assertTrue(content.contains("Kitchen"));
            assertTrue(content.contains("5 of 6 completed"));assertTrue(content.contains("83%"));assertTrue(content.replaceAll("\\s+"," ").contains("Recorded by: Example Recorder"));
        }
        String sample=System.getProperty("managers.pdf.samples");
        if(sample!=null){Path folder=Path.of(sample);Files.createDirectories(folder);Files.write(folder.resolve("short-full.pdf"),bytes);}
    }
    @Test void matchingSyntheticDashboardPreview()throws Exception{
        var day=LocalDate.of(2026,12,30);var now=Instant.parse("2026-12-31T00:01:00Z");
        var descriptions=List.of("Service opened on schedule. Reservations and floor plan reviewed.",
            "Closing completed. Cash and card records reviewed; no issues reported.",
            "Kitchen cleaned and stock checked. Handover ready for the next shift.");
        var keys=List.of("OPENING","CLOSING","KITCHEN");
        List<ManagersNoteView.SectionView> sections=new ArrayList<>();
        for(int i=0;i<3;i++)sections.add(new ManagersNoteView.SectionView(keys.get(i),i==2?"Example Chef":"Example Manager",List.of(
            new ManagersNoteView.NoteView(UUID.randomUUID().toString(),descriptions.get(i),i==2?"Example Chef":"Example Manager",i==2?"EC":"EM",now))));
        var labels=List.of("Tills counted","Safe counted","Credit card tip sheet filled","Cash tip sheet filled","Weekly lodgement sheet filled","Aprobation of Daily Hs");
        List<ManagersNoteView.ChecklistView> closing=new ArrayList<>();
        for(int i=0;i<6;i++){
            boolean complete=i<2||i==5;
            closing.add(new ManagersNoteView.ChecklistView("TASK"+i,labels.get(i),"CLOSING",complete,
                complete?"Example Recorder":null,complete?"ER":null,complete?now:null,complete?12L:null,
                complete?"Example Manager":null,complete?"EM":null,complete?9L:null));
        }
        var report=new ManagersNoteView(5L,2L,"Synthetic Location",day,2,"FINALIZED",sections,closing,"Example Manager",now);
        var sales=new Sales("FINAL",new BigDecimal("2088.94"),new BigDecimal("6265.77"),new BigDecimal("1700.00"),new BigDecimal("5000.00"),
            day.minusWeeks(52),now,0,0,0,0,0,0,false,false);
        var snapshot=new Snapshot(report,sales);byte[] bytes=create(snapshot);
        assertEquals(List.of("Tills counted","Safe counted","Aprobation of Daily Hs","Credit card tip sheet filled","Cash tip sheet filled","Weekly lodgement sheet filled"),
            present(snapshot).closing().stream().map(Task::label).toList());
        try(var pdf=Loader.loadPDF(bytes)){
            assertEquals(1,pdf.getNumberOfPages());
            String content=new PDFTextStripper().getText(pdf);
            assertTrue(content.contains("3 of 6 completed"));assertTrue(content.contains("50%"));assertTrue(content.replaceAll("€\\s+","€").contains("+€1,265.77"));
        }
        String sample=System.getProperty("managers.pdf.samples");
        if(sample!=null){
            Path folder=Path.of(sample);Files.createDirectories(folder);Files.write(folder.resolve("dashboard.pdf"),bytes);
            Files.writeString(folder.resolve("dashboard-email.json"),new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(
                Map.of("location",report.locationName(),"report",present(snapshot))));
        }
    }
    @Test void longNotesPaginateAndUnsupportedGlyphsAreNotSilentlyLost()throws Exception{
        LocalDate day=LocalDate.of(2026,12,30);Instant now=Instant.parse("2026-12-31T00:00:00Z");
        var text="Start 🌈 "+("Synthetic long daily report. ".repeat(600))+" END-MARKER";
        var note=new ManagersNoteView.NoteView(UUID.randomUUID().toString(),text,"Synthetic user","SU",now);
        var report=new ManagersNoteView(5L,2L,"Synthetic Location",day,2,"DRAFT",
            List.of(new ManagersNoteView.SectionView("OPENING","Responsible",List.of(note))),
            List.of(new ManagersNoteView.ChecklistView("SAFE","Safe counted","CLOSING",true,"Synthetic user","SU",now)),null,null);
        var sales=new Sales("UNAVAILABLE",null,null,null,null,day.minusWeeks(52),null,null,null,null,null,null,null,true,true);
        byte[] bytes=create(new Snapshot(report,sales));
        try(var pdf=Loader.loadPDF(bytes)){
            assertTrue(pdf.getNumberOfPages()>1);
            String content=new PDFTextStripper().getText(pdf);
            assertTrue(content.contains("END-MARKER"));
            assertTrue(content.contains("[U+1F308]"));
            assertTrue(content.contains("DRAFT"));
            assertTrue(content.contains("SAFE counted")||content.contains("Safe counted"));
            assertTrue(content.contains("UNAVAILABLE"));
            assertTrue(content.contains("No orders for comparison date confirmed"));
        }
    }
}
