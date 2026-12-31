package com.barstock.managersnotes.mail;

import com.barstock.managersnotes.ManagersNoteView;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.barstock.managersnotes.mail.ManagersNoteDocuments.*;

class ManagersNoteDocumentsTests {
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
