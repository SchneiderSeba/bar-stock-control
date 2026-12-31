package com.barstock.managersnotes.toast;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

import static com.barstock.managersnotes.toast.ToastSalesCalculator.*;
import static org.junit.jupiter.api.Assertions.*;

class ToastSalesCalculatorTests {
    static final ObjectMapper JSON=new ObjectMapper();
    static final LocalDate DAY=LocalDate.of(2026,12,30);
    static final String FOOD=id("food"),BEER=id("beer");
    static String id(String name){return UUID.nameUUIDFromBytes(("synthetic-toast-"+name).getBytes(StandardCharsets.UTF_8)).toString();}
    static ObjectNode check(String name,String total,String category,boolean closed){
        ObjectNode c=JSON.createObjectNode().put("guid",id(name)).put("amount",new BigDecimal(total)).put("paymentStatus",closed?"CLOSED":"OPEN");
        if(closed)c.put("closedDate","2026-12-30T20:00:00Z");
        c.putArray("selections").addObject().put("guid",id(name+"item")).put("price",new BigDecimal(total)).putObject("salesCategory").put("guid",category);
        return c;
    }
    static ObjectNode order(String name,ObjectNode... checks){
        var o=JSON.createObjectNode().put("guid",id(name));var list=o.putArray("checks");
        for(var c:checks)list.add(c);return o;
    }
    static class Fixture implements Source {
        Map<LocalDate,List<JsonNode>> orders=new HashMap<>();
        Map<LocalDate,List<String>> refunds=new HashMap<>();
        Map<String,JsonNode> details=new HashMap<>(),payments=new HashMap<>();
        public List<JsonNode> categories(){return List.of(JSON.createObjectNode().put("name","Food").put("guid",FOOD),JSON.createObjectNode().put("name","Beer").put("guid",BEER));}
        public List<JsonNode> orders(LocalDate d){return orders.getOrDefault(d,List.of());}
        public List<String> refundIds(LocalDate d){return refunds.getOrDefault(d,List.of());}
        public JsonNode payment(String id){return payments.get(id);}
        public JsonNode order(String id){return details.get(id);}
        void day(LocalDate date,String key,ObjectNode... c){orders.put(date,List.of(ToastSalesCalculatorTests.order(key,c)));}
        void history(LocalDate date){day(date.minusWeeks(52),"past-"+date,check("past-check-"+date,"100.50",FOOD,true));}
    }
    static class MemoryLedger implements Ledger {
        Map<String,Receipt> rows=new HashMap<>();
        public Map<String,Receipt> lookup(Set<String> keys){var found=new HashMap<String,Receipt>();keys.forEach(k->{if(rows.containsKey(k))found.put(k,rows.get(k));});return found;}
        public List<Receipt> pending(){return rows.values().stream().filter(r->r.state().equals("PENDING")).toList();}
        void publish(Result result){for(var t:result.transitions())rows.put(t.key(),new Receipt(t.key(),t.origin(),t.state()));}
    }

    @Test void netCentsFoodDeferredFundraisingAndSameWeekdayHistorical(){
        var fixture=new Fixture();var a=check("a","12.34",FOOD,true);var b=check("b","22.01",BEER,true);
        a.put("amount",new BigDecimal("14.34"));
        a.withArray("selections").addObject().put("price",new BigDecimal("1.50")).put("deferred",true).putObject("salesCategory").put("guid",FOOD);
        a.putArray("appliedServiceCharges").addObject().put("chargeAmount",new BigDecimal("0.50")).put("serviceChargeCategory","FUNDRAISING_CAMPAIGN");
        fixture.day(DAY,"today",a,b);fixture.history(DAY);
        Result r=calculate(fixture,DAY,EMPTY_LEDGER);
        assertEquals(3435,r.today().total());assertEquals(1234,r.today().food());
        assertEquals(10050,r.prior().total());assertEquals(DayOfWeek.WEDNESDAY,DAY.minusWeeks(52).getDayOfWeek());
    }
    @Test void pendingCurrentObservationWinsThenReceiptSurvivesReappearance(){
        var f=new Fixture();var ledger=new MemoryLedger();
        var currentOpen=check("carry","13.57",BEER,false);
        f.day(DAY,"original",check("closed","60",FOOD,true),currentOpen);f.history(DAY);
        var first=calculate(f,DAY,ledger);assertEquals(6000,first.today().total());assertEquals(1,first.pending());ledger.publish(first);
        var next=DAY.plusDays(1);f.day(next,"next",check("carry","13.57",BEER,true),check("other","20.50",FOOD,true));f.history(next);
        var second=calculate(f,next,ledger);assertEquals(3407,second.today().total());assertEquals(2050,second.today().food());
        assertEquals(0,second.pending());assertEquals(1,second.carried());ledger.publish(second);
        next=next.plusDays(1);f.day(next,"third",check("carry","13.57",BEER,true),check("other","20.50",FOOD,true));f.history(next);
        var third=calculate(f,next,ledger);assertEquals(0,third.today().total());assertEquals(2,third.duplicates());assertTrue(third.transitions().isEmpty());
    }
    @Test void inaccessibleOriginRetainsPendingAndOriginClosureCarriesOnlyOnce(){
        var f=new Fixture();var l=new MemoryLedger();f.day(DAY,"a",check("p","3.45",FOOD,false));f.history(DAY);
        l.publish(calculate(f,DAY,l));
        var tomorrow=DAY.plusDays(1);f.orders.remove(DAY);f.day(tomorrow,"b",check("b","8.00",BEER,true));f.history(tomorrow);
        var missing=calculate(f,tomorrow,l);assertEquals(1,missing.pending());assertEquals(1,missing.missing());l.publish(missing);
        f.day(DAY,"a",check("p","3.45",FOOD,true));var later=tomorrow.plusDays(1);f.day(later,"c",check("c","4.00",FOOD,true));f.history(later);
        var recovered=calculate(f,later,l);assertEquals(745,recovered.today().total());assertEquals(1,recovered.carried());l.publish(recovered);
        assertTrue(l.pending().isEmpty());
    }
    @Test void noDataDuplicateInvalidCategoryOrMoneyNeverProduceFalseZero(){
        var f=new Fixture();f.history(DAY);
        assertThrows(Hold.class,()->calculate(f,DAY,EMPTY_LEDGER));
        f.day(DAY,"dup",check("duplicated","1",FOOD,true),check("duplicated","1",FOOD,true));
        assertThrows(Hold.class,()->calculate(f,DAY,EMPTY_LEDGER));
        f.day(DAY,"unknown",check("unknown","1",id("unknown-category"),true));
        assertThrows(Hold.class,()->calculate(f,DAY,EMPTY_LEDGER));
        f.day(DAY,"cent",check("cent","1.001",FOOD,true));
        assertThrows(Hold.class,()->calculate(f,DAY,EMPTY_LEDGER));
        f.day(DAY,"none",check("no-history","1",FOOD,true));f.orders.remove(DAY.minusWeeks(52));
        assertThrows(Hold.class,()->calculate(f,DAY,EMPTY_LEDGER));
    }
    private static void historicalRefund(Fixture f,boolean ambiguous,boolean offDate){
        LocalDate old=DAY.minusWeeks(52);
        var c=check("historic-refund","100.00",BEER,true);
        var tx=id("transaction");var payId=id("payment");
        var r=c.withArray("selections").get(0);
        ((ObjectNode)r).putObject("refundDetails").put("refundAmount",new BigDecimal("12.34"))
            .put("taxRefundAmount",new BigDecimal(ambiguous?"2.65":"2.66")).putObject("refundTransaction").put("guid",tx);
        var p=c.putArray("payments").addObject().put("guid",payId).put("orderGuid",id("historic-order")).put("checkGuid",c.path("guid").asText());
        p.putObject("refund").put("refundAmount",new BigDecimal("15.00")).put("tipRefundAmount",0)
            .put("refundBusinessDate",(offDate?old.plusDays(1):old).toString().replace("-","")).putObject("refundTransaction").put("guid",tx);
        var o=order("historic-order",c);f.orders.put(old,List.of(o));f.details.put(o.path("guid").asText(),o);f.payments.put(payId,p);
        if(!offDate)f.refunds.put(old,List.of(payId));
    }
    @Test void authoritativeRefundAllocationReducesHistoricalNonfoodOnly(){
        var f=new Fixture();f.day(DAY,"today",check("food","30.00",FOOD,true));historicalRefund(f,false,false);
        var r=calculate(f,DAY,EMPTY_LEDGER);
        assertEquals(3000,r.today().total());assertEquals(3000,r.today().food());assertEquals(8766,r.prior().total());assertEquals(0,r.prior().food());
    }
    @Test void unallocatedRefundFailsClosedAndOtherBusinessDateIsNotSubtracted(){
        var f=new Fixture();f.day(DAY,"today",check("food","30.00",FOOD,true));historicalRefund(f,true,false);
        assertThrows(Hold.class,()->calculate(f,DAY,EMPTY_LEDGER));
        historicalRefund(f,false,true);f.refunds.clear();
        assertEquals(10000,calculate(f,DAY,EMPTY_LEDGER).prior().total());
    }
    @Test void changingRefundMembershipBlocksPublication(){
        var f=new Fixture(){int historical;
            @Override public List<String> refundIds(LocalDate day){if(day.equals(DAY.minusWeeks(52))&&++historical>1)return List.of();return super.refundIds(day);}
        };
        f.day(DAY,"today",check("food","30.00",FOOD,true));historicalRefund(f,false,false);
        assertThrows(Hold.class,()->calculate(f,DAY,EMPTY_LEDGER));
    }
    @Test void fridaySaturdayAndDublinDaylightSavings(){
        assertEquals(Instant.parse("2027-01-02T00:30:00Z"),ManagersToastService.cutoff(LocalDate.of(2027,1,1)));
        assertEquals(Instant.parse("2027-01-03T00:30:00Z"),ManagersToastService.cutoff(LocalDate.of(2027,1,2)));
        assertEquals(Instant.parse("2027-01-04T00:00:00Z"),ManagersToastService.cutoff(LocalDate.of(2027,1,3)));
        assertEquals(Instant.parse("2026-07-04T23:30:00Z"),ManagersToastService.cutoff(LocalDate.of(2026,7,4)));
    }
    @Test void secretIsAuthenticatedAndBoundToCompanyLocalAndRestaurant(){
        var box=new ToastSecretBox(JSON,Base64.getEncoder().encodeToString(new byte[32]));
        var c=new ToastSecretBox.Credentials("synthetic-client","synthetic-secret");
        String encoded=box.encrypt(c,1,2,id("restaurant"));
        assertFalse(encoded.contains("synthetic-secret"));assertEquals(c,box.decrypt(encoded,1,2,id("restaurant")));
        assertThrows(Hold.class,()->box.decrypt(encoded,2,2,id("restaurant")));
        assertThrows(Hold.class,()->box.decrypt(encoded,1,3,id("restaurant")));
        assertThrows(Hold.class,()->box.decrypt(encoded,1,2,id("other")));
        assertFalse(new ToastSecretBox(JSON,"").available());
    }
    @Test void approvedEmptyStillCarriesPendingAndChecksRefundsAndDoesNotMaskMalformedOrders(){
        var f=new Fixture();var l=new MemoryLedger();f.day(DAY,"prior-open",check("closure-carry","8.76",FOOD,false));f.history(DAY);
        l.publish(calculate(f,DAY,l));
        LocalDate next=DAY.plusDays(1);f.day(DAY,"prior-open",check("closure-carry","8.76",FOOD,true));
        assertThrows(Hold.class,()->calculate(f,next,l,d->d.equals(next))); // historical still needs evidence
        var r=calculate(f,next,l,d->true);assertEquals(876,r.today().total());assertEquals(1,r.carried());
        f.orders.put(next,List.of(order("malformed-with-no-checks")));
        assertThrows(Hold.class,()->calculate(f,next,l,d->true)); // successful nonempty orders without checks is not zero
    }

}
