package com.barstock.managersnotes.toast;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;

/** Pure bounded financial reconciliation. Nothing in this layer writes or logs raw Toast records. */
final class ToastSalesCalculator {
    static final Pattern GUID = Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$", Pattern.CASE_INSENSITIVE);
    static final class Hold extends RuntimeException {
        Hold(String reason) { super(reason, null, false, false); }
    }

    interface Source {
        List<JsonNode> categories();
        List<JsonNode> orders(LocalDate day);
        List<String> refundIds(LocalDate day);
        JsonNode payment(String id);
        JsonNode order(String id);
    }
    interface Ledger {
        Map<String, Receipt> lookup(Set<String> keys);
        List<Receipt> pending();
    }
    static final Ledger EMPTY_LEDGER = new Ledger() {
        public Map<String, Receipt> lookup(Set<String> keys) { return Map.of(); }
        public List<Receipt> pending() { return List.of(); }
    };
    record Receipt(String key, LocalDate origin, String state) {}
    record Transition(String key, LocalDate origin, String state) {}
    record Check(String key, JsonNode order, JsonNode check, boolean voided) {
        boolean closed() { return !check.path("closedDate").asText("").isBlank() && "CLOSED".equals(check.path("paymentStatus").asText()); }
    }
    record Category(String food, Set<String> known) {}
    record Amount(long total, long food, int unknown) {
        BigDecimal totalMoney() { return BigDecimal.valueOf(total, 2); }
        BigDecimal foodMoney() { return BigDecimal.valueOf(food, 2); }
    }
    record Result(Amount today, Amount prior, int pending, int carried, int missing, int duplicates,
                  int historicalPending, List<Transition> transitions) {}

    static Result calculate(Source source, LocalDate day, Ledger ledger) {
        return calculate(source,day,ledger,d->false);
    }
    static Result calculate(Source source, LocalDate day, Ledger ledger, java.util.function.Predicate<LocalDate> confirmedEmpty) {
        var cats = categories(source.categories());
        List<JsonNode> current = source.orders(day);
        Map<String, Check> checks = index(current);
        require(!checks.isEmpty()||current.isEmpty()&&confirmedEmpty.test(day),
                "Sin pedidos verificables del día; concilia en Toast Web antes de confirmar una jornada vacía.");
        List<Receipt> pending = ledger.pending();
        require(pending.size() <= 5000, "Demasiados checks pendientes; revisar arrastre.");
        Map<String, Receipt> known = ledger.lookup(checks.keySet());
        Map<String, Check> selected = new LinkedHashMap<>();
        Map<String, Transition> changes = new LinkedHashMap<>();
        Map<LocalDate, Map<String, Check>> observations = new HashMap<>();
        observations.put(day, checks);
        Set<String> pendingKeys = new HashSet<>();
        List<Check> carried = new ArrayList<>();
        int missing = 0, duplicates = 0, unresolved = 0;
        for (Receipt p : pending) {
            require(p.origin().isBefore(day), "Arrastre de fecha actual o posterior; revisar secuencia.");
            require(pendingKeys.add(p.key()) && p.state().equals("PENDING"), "Arrastre inválido.");
            Check e = checks.get(p.key());
            if (e == null) {
                if (!observations.containsKey(p.origin())) {
                    // A temporarily unavailable origin remains unresolved, never a void or sale.
                    List<JsonNode> origin=null;
                    try { origin=source.orders(p.origin()); } catch(Hold ignored){}
                    observations.put(p.origin(), origin==null?Map.of():index(origin));
                }
                e = observations.get(p.origin()).get(p.key());
            }
            if (e == null) { missing++; unresolved++; continue; }
            if (e.voided()) changes.put(p.key(), new Transition(p.key(), p.origin(), "VOIDED"));
            else if (!e.closed()) unresolved++;
            else {
                selected.put(p.key(), e); carried.add(e);
                changes.put(p.key(), new Transition(p.key(), p.origin(), "SETTLED"));
            }
        }
        for (Check e : checks.values()) {
            Receipt existing = known.get(e.key());
            if (existing != null && !existing.state().equals("PENDING")) { duplicates++; continue; }
            if (pendingKeys.contains(e.key())) continue;
            require(existing == null, "Check pendiente ausente del arrastre.");
            if (e.voided()) continue;
            if (e.closed()) {
                selected.put(e.key(), e);
                changes.put(e.key(), new Transition(e.key(), day, "SETTLED"));
            } else {
                changes.put(e.key(), new Transition(e.key(), day, "PENDING"));
                unresolved++;
            }
        }

        // Historical comparison uses the real weekday 364 days earlier, not this ledger.
        LocalDate priorDay = day.minusWeeks(52);
        List<JsonNode> history = source.orders(priorDay);
        Map<String, Check> historical = index(history);
        require(!historical.isEmpty()||history.isEmpty()&&confirmedEmpty.test(priorDay),
                "Sin pedidos históricos verificables; concilia esa fecha en Toast Web antes de confirmar una jornada vacía.");
        List<Check> prior = historical.values().stream().filter(e -> !e.voided() && e.closed()).toList();
        int historicalPending = (int) historical.values().stream().filter(e -> !e.voided() && !e.closed()).count();
        // Inspect only the pending origin checks actually carried, without double-scanning the current day.
        var currentSignals = new ArrayList<>(current);
        for (Check e : carried) {
            if (!checks.containsKey(e.key())) {
                var obj = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
                obj.set("checks", com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode().add(e.check()));
                currentSignals.add(obj);
            }
        }
        Amount actual = subtract(baseline(selected.values(), cats), reconcileRefunds(source, day, cats, currentSignals));
        Amount comparison = subtract(baseline(prior, cats), reconcileRefunds(source, priorDay, cats, history));
        return new Result(actual, comparison, unresolved, carried.size(), missing, duplicates, historicalPending, List.copyOf(changes.values()));
    }

    private static Amount subtract(Amount base, RefundAllocation refund) {
        return new Amount(Math.subtractExact(base.total(), refund.total), Math.subtractExact(base.food(), refund.food), base.unknown());
    }
    private static Category categories(List<JsonNode> rows) {
        Set<String> known = new HashSet<>(), food = new HashSet<>();
        for (JsonNode c : rows) {
            String id = c.path("guid").asText("");
            if (id.isBlank()) continue;
            id = guid(id);
            known.add(id);
            if ("food".equals(c.path("name").asText("").strip().toLowerCase(Locale.ROOT))) food.add(id);
        }
        require(food.size() == 1, "Categoría Food no identificada de forma única.");
        return new Category(food.iterator().next(), Set.copyOf(known));
    }
    private static Map<String, Check> index(List<JsonNode> orders) {
        Map<String, Check> result = new LinkedHashMap<>();
        Set<String> orderIds = new HashSet<>();
        for (JsonNode order : orders) {
            require(orderIds.add(guid(order.path("guid").asText())), "Pedidos duplicados o sin GUID.");
            for (JsonNode c : array(order.get("checks"))) {
                String id = hash(guid(c.path("guid").asText()));
                boolean voided = flag(order, "voided") || flag(order, "deleted") || flag(order, "excessFood")
                    || flag(c, "voided") || flag(c, "deleted");
                require(result.put(id, new Check(id, order, c, voided)) == null, "Check GUID duplicado dentro de la lectura.");
            }
        }
        return result;
    }

    /** Toast check.amount is the pre-tax net basis. Gift/deferred balances and fundraising are excluded. */
    private static Amount baseline(Collection<Check> entries, Category cats) {
        long total = 0, food = 0; int unknown = 0;
        for (Check e : entries) {
            JsonNode c = e.check();
            require(e.closed() && !e.voided(), "Check no confirmado como CLOSED.");
            total = add(total, cents(c.get("amount"), true));
            for (JsonNode s : array(c.get("selections"))) {
                if (flag(s, "voided")) continue;
                long price = cents(s.get("price"), true);
                if (deferred(s)) { total = Math.subtractExact(total, price); continue; }
                String cat = category(s);
                if (cats.food().equals(cat)) food = add(food, price);
                else if (cat.isEmpty()) unknown++;
                else if (!cats.known().contains(cat)) { unknown++; require(price == 0, "Categoría desconocida con importe; revisar Food."); }
            }
            for (JsonNode s : array(c.get("appliedServiceCharges")))
                if ("FUNDRAISING_CAMPAIGN".equals(s.path("serviceChargeCategory").asText()))
                    total = Math.subtractExact(total, cents(s.get("chargeAmount"), true));
        }
        require(total >= 0 && food >= 0, "Ventas base no reconciliadas.");
        return new Amount(total, food, unknown);
    }

    private static boolean deferred(JsonNode item) { return flag(item, "deferred") || "HOUSE_ACCOUNT_PAY_BALANCE".equals(item.path("selectionType").asText()); }
    private static boolean flag(JsonNode n, String key) { return n.path(key).asBoolean(false); }
    private static String category(JsonNode item) {
        String cat = item.path("salesCategory").path("guid").asText("");
        return cat.isBlank() ? "" : guid(cat);
    }
    static long cents(JsonNode n, boolean required) {
        require(n != null && !n.isNull() || !required, "Falta importe.");
        if (n == null || n.isNull()) return 0;
        require(n.isNumber(), "Importe inválido.");
        try { return n.decimalValue().movePointRight(2).longValueExact(); }
        catch (ArithmeticException e) { throw new Hold("Importe fuera de rango o no expresado en céntimos."); }
    }
    private static long add(long a, long b) { return Math.addExact(a, b); }
    private static void require(boolean condition, String reason) { if (!condition) throw new Hold(reason); }
    static List<JsonNode> array(JsonNode n) {
        if (n == null || n.isNull()) return List.of();
        require(n.isArray(), "Respuesta Toast inesperada.");
        List<JsonNode> items = new ArrayList<>(n.size()); n.forEach(items::add); return items;
    }
    static String guid(String id) { require(id != null && GUID.matcher(id).matches(), "GUID Toast inválido."); return id.toLowerCase(Locale.ROOT); }
    private static String hash(String id) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(id.getBytes(StandardCharsets.US_ASCII))); }
        catch (Exception ex) { throw new IllegalStateException("SHA-256 no disponible."); }
    }

    // Refund payment gross excludes tips. Allocate only exact net/tax components to refund business date.
    private record RefundMoney(long net, long tax, long tip, long open) {}
    private record Group(String order, String check, long gross) {}
    private static final class RefundAllocation { long total, food, gross; }
    private static String tx(JsonNode r) {
        String id = r.path("refundTransaction").path("guid").asText("");
        return GUID.matcher(id).matches() ? id.toLowerCase(Locale.ROOT) : null;
    }
    private static RefundMoney refundMoney(JsonNode r) {
        if (r == null || r.isNull()) return null;
        require(r.isObject(), "Detalle de devolución inválido.");
        long net = cents(r.get("refundAmount"),false), tax = cents(r.get("taxRefundAmount"),false),
             tip = cents(r.get("tipRefundAmount"),false), open = cents(r.get("openAmountRefund"),false);
        require(net>=0 && tax>=0 && tip>=0 && open>=0,"Importe de devolución negativo.");
        return net==0 && tax==0 && tip==0 && open==0 ? null : new RefundMoney(net,tax,tip,open);
    }
    private static String compact(LocalDate d) { return d.toString().replace("-", ""); }
    private static List<String> refundIds(Source source, LocalDate day) {
        var ids = source.refundIds(day); require(ids.size()<=300,"Demasiadas devoluciones para una lectura segura.");
        var unique = new TreeSet<String>();
        for (String id : ids) require(unique.add(guid(id)),"Lista de devoluciones duplicada.");
        return List.copyOf(unique);
    }
    private static RefundAllocation reconcileRefunds(Source source, LocalDate day, Category cats, List<JsonNode> signals) {
        var ids = refundIds(source, day);
        Map<String,Group> groups = new LinkedHashMap<>();
        Map<String,JsonNode> orders = new HashMap<>();
        for (String id: ids) {
            JsonNode p=source.payment(id),r=p.path("refund");
            require(guid(p.path("guid").asText()).equals(id)&&compact(day).equals(r.path("refundBusinessDate").asText()),
                    "Pago o fecha de devolución no verificable.");
            long gross=cents(r.get("refundAmount"),true), tip=cents(r.get("tipRefundAmount"),true);
            require(gross>=0&&tip>=0,"Importe de devolución negativo.");
            String tx=tx(r),order=guid(p.path("orderGuid").asText()),check=guid(p.path("checkGuid").asText());
            require(tx!=null,"Vínculo de devolución no verificable.");
            Group g=groups.get(tx);
            require(g==null||g.order().equals(order)&&g.check().equals(check),"Transacción vinculada a checks diferentes.");
            groups.put(tx, new Group(order,check,add(g==null?0:g.gross(),gross)));
        }
        RefundAllocation result=new RefundAllocation();
        for (var entry: groups.entrySet()) {
            String transaction=entry.getKey(); Group g=entry.getValue();
            if(g.gross()==0)continue; // Tip-only refund does not affect net sales.
            JsonNode o=orders.computeIfAbsent(g.order(), source::order);
            require(guid(o.path("guid").asText()).equals(g.order()),"Pedido de devolución no coincide.");
            var matches=array(o.get("checks")).stream().filter(c->g.check().equals(guid(c.path("guid").asText()))).toList();
            require(matches.size()==1,"Check de devolución no identificado.");
            JsonNode c=matches.get(0);
            require(!flag(o,"voided")&&!flag(o,"deleted")&&!flag(o,"excessFood")&&!flag(c,"voided")&&!flag(c,"deleted"),"Devolución de venta excluida no verificable.");
            RefundAllocation local=new RefundAllocation();
            for(JsonNode item:array(c.get("selections"))) walk(item,null,false,false,0,transaction,cats,local);
            for(JsonNode charge:array(c.get("appliedServiceCharges"))) {
                RefundMoney m=matching(charge.get("refundDetails"),transaction);
                if(m==null)continue;
                if("FUNDRAISING_CAMPAIGN".equals(charge.path("serviceChargeCategory").asText())) allocate(m,false,false,local);
                else if(charge.path("gratuity").isBoolean()) allocate(m,!charge.path("gratuity").booleanValue(),false,local);
                else throw new Hold("Tipo de cargo de devolución no verificable.");
            }
            for(JsonNode detail:array(c.get("refundDetails"))) if(matching(detail,transaction)!=null)
                throw new Hold("Devolución personalizada del check sin asignación.");
            require(local.gross==g.gross(),"Céntimos de devolución no coinciden con componentes.");
            result.total=add(result.total,local.total);result.food=add(result.food,local.food);
        }
        verifySignals(signals, day, groups.keySet());
        require(refundIds(source,day).equals(ids),"Lista de devoluciones cambió; reintentar.");
        return result;
    }
    private static RefundMoney matching(JsonNode r, String transaction) {
        RefundMoney m=refundMoney(r);if(m==null)return null;
        String link=tx(r);require(link!=null,"Componente de devolución sin vínculo.");
        if(!link.equals(transaction))return null;
        require(r.path("refundAmount").isNumber()&&r.path("taxRefundAmount").isNumber(),"Componente de devolución sin importe o IVA.");
        return m;
    }
    private static void allocate(RefundMoney m,boolean net,boolean food,RefundAllocation a) {
        require(m.open()==0&&m.tip()==0,"Campos de devolución ambiguos.");
        a.gross=add(a.gross,add(m.net(),m.tax()));
        if(net)a.total=add(a.total,m.net());
        if(food)a.food=add(a.food,m.net());
    }
    private static void walk(JsonNode item,String parent,boolean alreadyIncluded,boolean excluded,int depth,String transaction,Category cats,RefundAllocation a) {
        require(depth<30,"Árbol de modificadores inválido.");
        String cat=category(item);RefundMoney m=matching(item.get("refundDetails"),transaction);
        boolean defer=excluded||deferred(item);
        // Item refundDetails includes child modifier upcharges. Avoid overlapping amounts.
        if(alreadyIncluded) {
            if(!defer&&(cat.isEmpty()||!cat.equals(parent))&&(m!=null||!item.path("price").isNumber()||cents(item.get("price"),false)!=0))
                throw new Hold("Categoría de modificador de devolución ambigua.");
        } else if(m!=null) {
            require(!flag(item,"voided"),"Componente de devolución anulado.");
            require(depth==0||!cat.isEmpty()&&cat.equals(parent),"Categoría de modificador de devolución ambigua.");
            if(defer)allocate(m,false,false,a);
            else if(cats.food().equals(cat))allocate(m,true,true,a);
            else if(cats.known().contains(cat))allocate(m,true,false,a);
            else throw new Hold("Categoría de devolución no mapeada.");
        }
        for(JsonNode child:array(item.get("modifiers")))walk(child,alreadyIncluded?parent:cat,alreadyIncluded||m!=null,defer,depth+1,transaction,cats,a);
    }
    private static void verifySignals(List<JsonNode> orders,LocalDate day,Set<String> dailyTransactions) {
        for(JsonNode order:orders)for(JsonNode check:array(order.get("checks"))) {
            Map<String,String> dates=new HashMap<>();
            for(JsonNode p:array(check.get("payments"))) {
                JsonNode r=p.get("refund"); if(refundMoney(r)==null)continue;
                String link=tx(r),date=r.path("refundBusinessDate").asText("");
                require(link!=null&&date.matches("\\d{8}"),"Devolución de pago sin fecha o vínculo verificable.");
                String previous=dates.putIfAbsent(link,date);
                require(previous==null||previous.equals(date),"Fecha de devolución contradictoria.");
                require(!date.equals(compact(day))||dailyTransactions.contains(link),"Devolución diaria ausente de lista autorizada.");
            }
            for(JsonNode detail:array(check.get("refundDetails"))) {
                require(refundMoney(detail)!=null,"Devolución de check sin detalle.");
                verifySignal(detail,dates,day,dailyTransactions);
            }
            for(JsonNode item:array(check.get("selections"))) signalWalk(item,dates,day,dailyTransactions,0);
            for(JsonNode charge:array(check.get("appliedServiceCharges"))) verifySignal(charge.get("refundDetails"),dates,day,dailyTransactions);
        }
    }
    private static void signalWalk(JsonNode item,Map<String,String> dates,LocalDate day,Set<String> dailyTransactions,int depth) {
        require(depth<30,"Árbol de modificadores inválido.");
        verifySignal(item.get("refundDetails"),dates,day,dailyTransactions);
        for(JsonNode child:array(item.get("modifiers")))signalWalk(child,dates,day,dailyTransactions,depth+1);
    }
    private static void verifySignal(JsonNode r,Map<String,String> dates,LocalDate day,Set<String> dailyTransactions) {
        if(refundMoney(r)==null)return;
        String link=tx(r);
        require(link!=null&&(dailyTransactions.contains(link)||dates.containsKey(link)&&!dates.get(link).equals(compact(day))),
                "Devolución de origen sin fecha o vínculo verificable.");
    }
}
