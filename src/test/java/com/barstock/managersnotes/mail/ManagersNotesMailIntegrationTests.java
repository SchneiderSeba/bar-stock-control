package com.barstock.managersnotes.mail;

import com.barstock.managersnotes.toast.ManagersToastService;
import com.barstock.model.PurchaseOrder.DeliveryStatus;
import com.barstock.model.ManagersNote;
import com.barstock.model.ManagerNoteMailDocument;
import com.barstock.repository.ManagersNoteRepository;
import com.barstock.repository.ManagerNoteMailDocumentRepository;
import com.barstock.managersnotes.ManagersNoteView;
import java.security.MessageDigest;
import com.barstock.orders.OrderMail;
import com.barstock.service.BusinessCalendar;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @WithMockUser(username="managers-test@example.invalid",roles="ADMIN")
class ManagersNotesMailIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired BusinessCalendar calendar;
    @Autowired ManagersNoteRepository reports;
    @Autowired ManagerNoteMailDocumentRepository documents;
    @MockitoBean OrderMail mail;
    @MockitoBean ManagersToastService sales;
    private static final String A="manager.one@example.invalid",B="manager.two@example.invalid";
    private final AtomicReference<String> state=new AtomicReference<>("FINAL");
    @BeforeEach void setupSales(){
        state.set("FINAL");
        when(sales.get(anyLong(),any(LocalDate.class))).thenAnswer(call->{
            LocalDate day=call.getArgument(1);
            return new ManagersToastService.SalesView(state.get(),new BigDecimal("100.01"),new BigDecimal("260.02"),
                new BigDecimal("110.00"),new BigDecimal("250.00"),day.minusWeeks(52),Instant.parse("2026-12-30T00:00:00Z"),
                1,2,"",day,0,1,0,0,true,true,true,false,false,false);
        });
    }
    private long location()throws Exception{
        return json.readTree(mvc.perform(post("/api/locations").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Synthetic Venue & Cafe\",\"address\":\"Test Street 1\"}"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asLong();
    }
    private String base(long id){return "/api/general/managers-notes/"+id+"/"+calendar.today().minusDays(1);}
    private JsonNode draft(String base)throws Exception{
        var body=json.createObjectNode().put("revision",0);var sections=body.putArray("sections");
        for(String key:List.of("OPENING","CLOSING","KITCHEN")){
            var section=sections.addObject().put("key",key).put("responsible","Synthetic "+key);
            section.putArray("notes").addObject().put("id",UUID.randomUUID().toString()).put("text","Check synthetic notes "+key+" <safe>");
        }
        long managerId=json.readTree(mvc.perform(post("/api/general/employees").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Synthetic Checklist Manager\",\"position\":\"FOH Supervisor\",\"sector\":\"MANAGERS\",\"team\":\"FLOOR\",\"active\":true}"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asLong();
        body.putArray("completedTasks").add("TILLS").add("OPENING_WALK");
        var assignments=body.putArray("taskAssignments");assignments.addObject().put("key","TILLS").put("managerId",managerId);assignments.addObject().put("key","OPENING_WALK").put("managerId",managerId);
        return json.readTree(mvc.perform(put(base).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.toString()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    private void finalizeReport(String base,JsonNode draft)throws Exception{
        mvc.perform(post(base+"/finalize").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"revision\":"+draft.path("revision").asLong()+"}")).andExpect(status().isOk());
    }
    private JsonNode panel(String base)throws Exception{
        return json.readTree(mvc.perform(get(base+"/mail")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    private void recipients(String base,long revision,String... list)throws Exception{
        var data=json.createObjectNode().put("revision",revision);var arr=data.putArray("recipients");for(String x:list)arr.add(x);
        mvc.perform(put(base+"/mail/recipients").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(data.toString())).andExpect(status().isOk());
    }
    private ObjectNode confirm(JsonNode panel,String recipient){
        return json.createObjectNode().put("confirmed",true).put("reportId",panel.path("reportId").asLong())
            .put("reportRevision",panel.path("reportRevision").asLong()).put("configRevision",panel.path("configRevision").asLong())
            .put("fingerprint",panel.path("fingerprint").asText()).put("recipient",recipient);
    }
    private JsonNode send(String base,ObjectNode body)throws Exception{
        return json.readTree(mvc.perform(post(base+"/mail/send").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.toString()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    private byte[] pdf(String base,String hash)throws Exception{
        return mvc.perform(get(base+"/mail/pdf").param("fingerprint",hash)).andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.APPLICATION_PDF)).andReturn().getResponse().getContentAsByteArray();
    }
    private static String text(byte[] bytes)throws Exception{
        try(var doc=Loader.loadPDF(bytes)){return new PDFTextStripper().getText(doc);}
    }

    // These records reproduce the exact pre-assignment serializer shape and component ordering.
    record OldCheck(String key,String label,String category,boolean completed,String author,String initials,Instant completedAt){}
    record OldReport(Long id,Long locationId,String locationName,LocalDate date,long revision,String state,
                     List<ManagersNoteView.SectionView> sections,List<OldCheck> checklist,String finalizedBy,Instant finalizedAt){}
    record OldSnapshot(OldReport report,ManagersNoteDocuments.Sales sales){}
    @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(ints={1,2})
    void oldFinalizedReportRetainsExactFingerprintAndArchivedPdf(int version)throws Exception{
        long loc=location();String base=base(loc);LocalDate date=calendar.today().minusDays(1);
        var blank=json.readTree(mvc.perform(get(base)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var content=json.createObjectNode();content.set("sections",blank.path("sections"));content.set("checklist",blank.path("checklist"));
        ((ObjectNode)content.path("checklist").get(13)).put("label","Cash dated, bagged and initialed");
        ((ObjectNode)content.path("checklist").get(8)).put("completed",true).put("author","Historical Actor").put("initials","HA").put("completedAt","2026-01-01T10:00:00Z");
        var row=new ManagersNote(loc,"Synthetic Venue & Cafe",date,content.toString());row.edit(content.toString());row.finalizeReport("Historical Finalizer",Instant.parse("2026-01-01T11:00:00Z"));reports.saveAndFlush(row);
        var report=json.readValue(mvc.perform(get(base)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),ManagersNoteView.class);
        var oldChecks=report.checklist().stream().map(c->new OldCheck(c.key(),c.label(),c.category(),c.completed(),c.author(),c.initials(),c.completedAt())).toList();
        var oldReport=new OldReport(report.id(),report.locationId(),report.locationName(),report.date(),report.revision(),report.state(),report.sections(),oldChecks,report.finalizedBy(),report.finalizedAt());
        var sale=new ManagersNoteDocuments.Sales("FINAL",new BigDecimal("100.01"),new BigDecimal("260.02"),new BigDecimal("110.00"),new BigDecimal("250.00"),date.minusWeeks(52),Instant.parse("2026-12-30T00:00:00Z"),1,2,0,1,0,0,false,false);
        byte[] oldJson=json.writeValueAsBytes(new OldSnapshot(oldReport,sale));
        var newSnapshot=new ManagersNoteDocuments.Snapshot(report,sale);
        assertArrayEquals(oldJson,json.writeValueAsBytes(newSnapshot),"Historical JSON bytes must not change after adding optional fields");
        var digest=MessageDigest.getInstance("SHA-256");
        if(version==2)digest.update("managers-pdf-v2:".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String hash=HexFormat.of().formatHex(digest.digest(oldJson));
        // Before storing the V1 archive, an obsolete pre-release confirmation must fail closed.
        assertNotEquals(hash,panel(base).path("fingerprint").asText());
        mvc.perform(get(base+"/mail/pdf").param("fingerprint",hash)).andExpect(status().isConflict());
        // Simulate actual previously archived bytes, including a section no longer printed by V2.
        byte[] existing;
        try(var oldPdf=new org.apache.pdfbox.pdmodel.PDDocument();var out=new java.io.ByteArrayOutputStream()){
            var oldPage=new org.apache.pdfbox.pdmodel.PDPage();oldPdf.addPage(oldPage);
            try(var stream=new org.apache.pdfbox.pdmodel.PDPageContentStream(oldPdf,oldPage)){
                stream.beginText();stream.setFont(new org.apache.pdfbox.pdmodel.font.PDType1Font(org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA),12);
                stream.newLineAtOffset(36,750);stream.showText(version==1?"Daily manager checklist":"V2 Closing checklist");stream.newLineAtOffset(0,-20);
                stream.showText("Cash dated, bagged and initialed");stream.newLineAtOffset(0,-20);stream.showText("Initials: HA | Historical Actor");stream.endText();
            }
            oldPdf.save(out);existing=out.toByteArray();
        }
        String text=text(existing);
        assertTrue(text.contains("Initials: HA"));assertTrue(text.contains("Historical Actor"));assertFalse(text.contains("Recorded by:"));
        assertTrue(text.contains("Cash dated, bagged and initialed"));
        documents.saveAndFlush(new ManagerNoteMailDocument(report.id(),loc,report.locationName(),date,report.revision(),hash,existing,Instant.now()));
        assertEquals(hash,panel(base).path("fingerprint").asText());assertArrayEquals(existing,pdf(base,hash));
        assertTrue(text(pdf(base,hash)).contains(version==1?"Daily manager checklist":"V2 Closing checklist"));
        recipients(base,0,A);var legacy=panel(base);
        String receipt=UUID.randomUUID().toString();
        when(mail.sendManagersReport(anyString(),eq(A),anyString(),any(),any())).thenReturn(receipt);
        var sent=send(base,confirm(legacy,A));assertEquals("SENT",sent.path("status").asText());
        var pdfCapture=ArgumentCaptor.forClass(byte[].class);
        verify(mail).sendManagersReport(anyString(),eq(A),anyString(),any(),pdfCapture.capture());
        assertArrayEquals(existing,pdfCapture.getValue());
        verify(mail,never()).sendManagersReportV3(anyString(),anyString(),anyString(),any(),any(),any());

    }

    @Test void finalReportOnlyExactRecipientAndSnapshotAndOncePerRecipient()throws Exception{
        String base=base(location());state.set("PROVISIONAL");var draft=draft(base);recipients(base,0,A,B);
        var before=panel(base);assertFalse(before.path("canSend").asBoolean());assertTrue(before.path("pdfAvailable").asBoolean());
        String draftText=text(pdf(base,before.path("fingerprint").asText()));
        assertTrue(draftText.contains("DRAFT"));assertTrue(draftText.contains("PROVISIONAL"));
        assertTrue(draftText.contains("Synthetic Venue & Cafe"));assertTrue(draftText.contains("Opening"));assertTrue(draftText.contains("Tills counted"));
        assertFalse(draftText.contains("Opening walk"));assertFalse(draftText.contains("Daily Manager Tasks"));
        assertTrue(draftText.contains("Aprobation of Daily Hs"));
        assertTrue(draftText.contains("Initials: SCM"));assertTrue(draftText.contains("Synthetic Checklist Manager"));assertTrue(draftText.contains("Recorded by:"));assertTrue(draftText.contains("100.01"));assertTrue(draftText.contains("250.00"));
        mvc.perform(post(base+"/mail/send").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm(before,A).toString())).andExpect(status().isConflict());
        finalizeReport(base,draft);
        var placeholder=panel(base);assertFalse(placeholder.path("canSend").asBoolean());
        state.set("FINAL");var active=panel(base);assertTrue(active.path("canSend").asBoolean());
        mvc.perform(get(base+"/mail/pdf").param("fingerprint",placeholder.path("fingerprint").asText())).andExpect(status().isConflict());
        String preview=text(pdf(base,active.path("fingerprint").asText()));assertTrue(preview.contains("FINALIZED"));assertTrue(preview.contains("FINAL"));
        mvc.perform(post(base+"/mail/send").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(confirm(active,"other@example.invalid").toString())).andExpect(status().isConflict());
        mvc.perform(post(base+"/mail/send").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(confirm(active,A).put("confirmed",false).toString())).andExpect(status().isBadRequest());
        verify(mail,never()).sendManagersReportV3(anyString(),anyString(),anyString(),any(),any(),any());
        String firstReceipt=UUID.randomUUID().toString(),secondReceipt=UUID.randomUUID().toString();
        when(mail.sendManagersReportV3(anyString(),anyString(),anyString(),any(),any(),any())).thenReturn(firstReceipt,secondReceipt);
        var first=send(base,confirm(active,A));assertEquals("SENT",first.path("status").asText());
        assertEquals(first.path("id"),send(base,confirm(active,A)).path("id"));
        var second=send(base,confirm(active,B));assertEquals("SENT",second.path("status").asText());assertNotEquals(first.path("id"),second.path("id"));
        var captured=ArgumentCaptor.forClass(byte[].class);
        var presentation=ArgumentCaptor.forClass(ManagersNoteDocuments.Presentation.class);
        verify(mail,times(2)).sendManagersReportV3(anyString(),anyString(),eq("Synthetic Venue & Cafe"),any(),captured.capture(),presentation.capture());
        assertEquals(presentation.getAllValues().get(0),presentation.getAllValues().get(1));
        assertEquals("+€10.02",presentation.getValue().total().delta());
        assertEquals(6,presentation.getValue().closing().size());
        assertEquals("Tills counted",presentation.getValue().closing().get(0).label());
        byte[] delivered=captured.getAllValues().get(0);
        assertArrayEquals(delivered,captured.getAllValues().get(1));assertArrayEquals(delivered,pdf(base,active.path("fingerprint").asText()));
        assertEquals(preview,text(delivered));
        var after=panel(base);assertEquals(2,after.path("deliveries").size());assertEquals(firstReceipt,after.path("deliveries").get(0).path("providerMessageId").asText());
        when(mail.lookupManagersReport(eq(firstReceipt),eq(A),eq(first.path("subject").asText()))).thenReturn(DeliveryStatus.DELIVERED);
        String deliveryPath=base+"/mail/deliveries/"+first.path("id").asText()+"/status";
        mvc.perform(post(deliveryPath).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk()).andExpect(jsonPath("$.deliveryStatus").value("DELIVERED"));
        mvc.perform(post(deliveryPath).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isTooManyRequests());
        String otherBase=base(location());
        mvc.perform(post(otherBase+"/mail/deliveries/"+first.path("id").asText()+"/status").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isNotFound());
        verify(mail,times(1)).lookupManagersReport(anyString(),anyString(),anyString());
    }

    @Test void staleSettingsOrdinaryUserAndDemoCannotSend()throws Exception{
        String base=base(location());finalizeReport(base,draft(base));recipients(base,0,A);var original=panel(base);
        recipients(base,1,B);
        mvc.perform(post(base+"/mail/send").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(confirm(original,A).toString())).andExpect(status().isConflict());
        mvc.perform(get(base+"/mail").with(user("ordinary").roles("USER"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.canManage").value(false)).andExpect(jsonPath("$.recipients.length()").value(0));
        mvc.perform(put(base+"/mail/recipients").with(user("ordinary").roles("USER")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"revision\":2,\"recipients\":[\"other@example.invalid\"]}")).andExpect(status().isForbidden());
        mvc.perform(post(base+"/mail/send").with(user("ordinary").roles("USER")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(confirm(panel(base),B).toString())).andExpect(status().isForbidden());
        mvc.perform(post(base+"/mail/send").header("X-BarStock-Workspace","demo").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(confirm(panel(base),B).toString())).andExpect(status().isForbidden());
        verify(mail,never()).sendManagersReportV3(anyString(),anyString(),anyString(),any(),any(),any());
    }

    @Test void onlyKnownPreProviderFailureCanRetryAndUncertainClaimNeverResends()throws Exception{
        String base=base(location());finalizeReport(base,draft(base));recipients(base,0,A,B);var panel=panel(base);
        String receipt=UUID.randomUUID().toString();
        when(mail.sendManagersReportV3(anyString(),eq(A),anyString(),any(),any(),any()))
            .thenThrow(new OrderMail.SendFailure("busy",true)).thenReturn(receipt);
        when(mail.sendManagersReportV3(anyString(),eq(B),anyString(),any(),any(),any()))
            .thenThrow(new OrderMail.SendFailure("provider_uncertain",false));
        var failed=send(base,confirm(panel,A));assertEquals("READY",failed.path("status").asText());
        var retried=send(base,confirm(panel,A));assertEquals("SENT",retried.path("status").asText());assertEquals(failed.path("id"),retried.path("id"));
        var uncertain=send(base,confirm(panel,B));assertEquals("UNCERTAIN",uncertain.path("status").asText());
        assertEquals(uncertain.path("id"),send(base,confirm(panel,B)).path("id"));
        verify(mail,times(2)).sendManagersReportV3(eq(retried.path("id").asText()),eq(A),anyString(),any(),any(),any());
        verify(mail,times(1)).sendManagersReportV3(eq(uncertain.path("id").asText()),eq(B),anyString(),any(),any(),any());
    }

    @Test void parallelRequestObservesCommittedClaimAndNeverCallsProviderAgain()throws Exception{
        String base=base(location());finalizeReport(base,draft(base));recipients(base,0,A);var body=confirm(panel(base),A);
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        when(mail.sendManagersReportV3(anyString(),eq(A),anyString(),any(),any(),any())).thenAnswer(call->{
            entered.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));return UUID.randomUUID().toString();
        });
        var executor=Executors.newSingleThreadExecutor();
        try{
            var first=executor.submit(()->json.readTree(mvc.perform(post(base+"/mail/send").with(user("managers-test@example.invalid").roles("ADMIN"))
                .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.toString())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()));
            assertTrue(entered.await(10,TimeUnit.SECONDS));var duplicate=send(base,body);assertEquals("SENDING",duplicate.path("status").asText());
            release.countDown();assertEquals("SENT",first.get(10,TimeUnit.SECONDS).path("status").asText());
            verify(mail,times(1)).sendManagersReportV3(eq(duplicate.path("id").asText()),eq(A),anyString(),any(),any(),any());
        }finally{release.countDown();executor.shutdownNow();}
    }
}
