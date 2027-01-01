package com.barstock.managersnotes.toast;

import com.barstock.demo.WorkspaceDataSource;
import com.barstock.service.BusinessCalendar;
import com.barstock.tenant.TenantContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.sql.*;
import java.time.*;
import java.util.*;

import static com.barstock.managersnotes.toast.ToastSalesCalculator.*;

/** Separate sales ledger: notes aren't touched. A durable lease covers HTTP outside the DB transaction. */
@Service
public class ManagersToastService {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final BusinessCalendar calendar;
    private final WorkspaceDataSource workspace;
    private final ToastSourceFactory source;
    private final ToastSecretBox secrets;
    private final boolean scheduling;
    private static final String CONFIG="SELECT * FROM manager_toast_configs WHERE location_id=?";
    private static final String SALES="SELECT * FROM manager_toast_sales WHERE location_id=?";
    private record Config(long locationId,String restaurant,String cipher,boolean auto,LocalDate first,LocalDate last,
                          long revision,String token,Instant lease,Instant attempt,LocalDate attemptDay,String error) {
        LocalDate next(){return last==null?first:last.plusDays(1);}
        @Override public String toString(){return "[Toast configuration]";}
    }
    private record Claim(Config config,String token,LocalDate day,boolean finals,boolean useLedger) {
        @Override public String toString(){return "[Toast refresh claim]";}
    }
    private record Saved(LocalDate date,String status,BigDecimal food,BigDecimal total,BigDecimal priorFood,BigDecimal priorTotal,
                         Instant updated,int pending,int carried,int missing,int duplicates,int historicalPending,int unknown) {}

    /** Read contract used by UI and PDF: null means no evidence, not zero. */
    public record SalesView(String state,BigDecimal todayFood,BigDecimal todayTotal,BigDecimal priorFood,BigDecimal priorTotal,
                            LocalDate priorDate,Instant updatedAt,Integer pendingChecks,Integer carriedChecks,String message,
                            LocalDate date,Integer missingChecks,Integer duplicateChecks,Integer historicalPending,Integer unknownCategories,
                            boolean configured,boolean canRefresh,boolean canConfigure,boolean busy,boolean approvedEmpty,boolean approvedPriorEmpty) {}
    public record ConfigView(boolean configured,String restaurantGuid,boolean autoEnabled,boolean schedulerEnabled,
                             boolean keyAvailable,LocalDate firstDay,LocalDate lastFinalDay,long revision,boolean busy) {}
    public record EmptyInput(LocalDate date,String reason,Boolean confirmed) {}
    public record EmptyView(LocalDate date,String actor,String reason,Instant confirmedAt) {}
    public record ConfigInput(String restaurantGuid,String clientId,String clientSecret,Boolean autoEnabled,LocalDate firstDay,Long revision) {
        @Override public String toString(){return "[Toast configuration input]";}
    }

    ManagersToastService(JdbcTemplate db,TransactionTemplate tx,BusinessCalendar calendar,WorkspaceDataSource workspace,
                         ToastSourceFactory source,ToastSecretBox secrets,
                         @Value("${BARSTOCK_TOAST_JOBS_ENABLED:false}") boolean scheduling){
        this.db=db;this.tx=tx;this.calendar=calendar;this.workspace=workspace;this.source=source;this.secrets=secrets;this.scheduling=scheduling;
    }
    static Instant cutoff(LocalDate day){
        int minutes=(day.getDayOfWeek()==DayOfWeek.FRIDAY||day.getDayOfWeek()==DayOfWeek.SATURDAY)?30:0;
        return day.plusDays(1).atStartOfDay(BusinessCalendar.ZONE).plusMinutes(minutes).toInstant();
    }
    private long company(){var scope=TenantContext.current();return scope==null?0:scope.companyId();}
    private boolean companyActive(){var scope=TenantContext.current();return scope==null||Boolean.TRUE.equals(db.queryForObject("SELECT active FROM public.companies WHERE id=? FOR SHARE",Boolean.class,scope.companyId()));}
    private boolean externalAllowed(){
        var scope=TenantContext.current();var auth=SecurityContextHolder.getContext().getAuthentication();
        boolean master=auth!=null&&auth.getAuthorities().stream().anyMatch(a->"ROLE_MASTER".equals(a.getAuthority()));
        return !workspace.isDemo()&&!master&&(scope==null||!scope.master());
    }
    private boolean admin(){
        var a=SecurityContextHolder.getContext().getAuthentication();
        return a!=null&&a.getAuthorities().stream().anyMatch(x->Set.of("ROLE_ADMIN","ROLE_COMPANY_ADMIN").contains(x.getAuthority()));
    }
    private void validateLocation(long locationId,boolean lock){
        if(locationId<1||db.query("SELECT id FROM bar_locations WHERE id=?"+(lock?" FOR UPDATE":""),
                (r,n)->r.getLong(1),locationId).isEmpty())throw status(HttpStatus.NOT_FOUND,"Localización no disponible.");
    }
    private static ResponseStatusException status(HttpStatus s,String reason){return new ResponseStatusException(s,reason);}
    private static Instant instant(ResultSet r,String column)throws SQLException{Timestamp t=r.getTimestamp(column);return t==null?null:t.toInstant();}
    private static LocalDate date(ResultSet r,String column)throws SQLException{return r.getObject(column,LocalDate.class);}
    private static Timestamp stamp(Instant i){return i==null?null:Timestamp.from(i);}
    private static final RowMapper<Config> CONFIG_ROW=(r,n)->new Config(r.getLong("location_id"),r.getString("restaurant_guid"),
        r.getString("credential_cipher"),r.getBoolean("auto_enabled"),date(r,"first_day"),date(r,"final_day"),r.getLong("revision"),
        r.getString("lease_token"),instant(r,"lease_until"),instant(r,"last_attempt"),date(r,"last_attempt_day"),r.getString("last_error"));
    private static final RowMapper<Saved> SAVED_ROW=(r,n)->new Saved(date(r,"business_date"),r.getString("status"),
        r.getBigDecimal("today_food"),r.getBigDecimal("today_total"),r.getBigDecimal("prior_food"),r.getBigDecimal("prior_total"),instant(r,"updated_at"),
        r.getInt("pending_checks"),r.getInt("carried_checks"),r.getInt("missing_checks"),r.getInt("duplicate_checks"),r.getInt("historical_pending"),r.getInt("unknown_categories"));
    private Config config(long location,boolean lock){return db.query(CONFIG+(lock?" FOR UPDATE":""),CONFIG_ROW,location).stream().findFirst().orElse(null);}
    private Saved saved(long location,LocalDate day){return db.query(SALES+" AND business_date=?",SAVED_ROW,location,day).stream().findFirst().orElse(null);}
    private boolean busy(Config c){return c!=null&&c.token()!=null&&c.lease()!=null&&calendar.now().isBefore(c.lease());}
    private void validateReadDay(LocalDate day){if(day==null||day.isBefore(LocalDate.of(2000,1,1))||day.isAfter(calendar.today().plusDays(366)))
            throw status(HttpStatus.BAD_REQUEST,"Fecha de ventas fuera de rango.");}
    private SalesView view(Config c,Saved s,LocalDate day,Set<LocalDate> approvals){
        boolean configured=c!=null&&secrets.available(),permitted=externalAllowed(),loading=busy(c);
        boolean canConfigure=permitted&&admin();
        String message="";
        if(!permitted)message="Conexión Toast deshabilitada en demo o soporte.";
        else if(c==null)message="Este local aún no tiene Toast configurado.";
        else if(!secrets.available())message="Falta la clave de cifrado Toast del servidor.";
        else if(loading)message="Lectura de Toast en curso.";
        else if(day.equals(c.attemptDay())&&c.error()!=null&&!c.error().isBlank())message=c.error();
        else if(s!=null&&"PROVISIONAL".equals(s.status()))message="Datos provisionales; no modifican el arrastre ni constituyen cierre definitivo.";
        else if(s!=null&&"FINAL".equals(s.status()))message="Ventas confirmadas de checks cerrados; pendientes quedan para la siguiente jornada.";
        else if(day.isAfter(calendar.today()))message="La jornada aún no empezó.";
        else if(c!=null&&day.isBefore(c.first()))message="Fecha anterior al inicio del registro de arrastres; solo consulta provisional.";
        boolean canRefresh=configured&&permitted&&!loading&&!day.isAfter(calendar.today())&&(s==null||!"FINAL".equals(s.status()));
        return new SalesView(s==null?"UNAVAILABLE":s.status(),s==null?null:s.food(),s==null?null:s.total(),s==null?null:s.priorFood(),s==null?null:s.priorTotal(),
            day.minusWeeks(52),s==null?null:s.updated(),s==null?null:s.pending(),s==null?null:s.carried(),message,day,s==null?null:s.missing(),
            s==null?null:s.duplicates(),s==null?null:s.historicalPending(),s==null?null:s.unknown(),configured,canRefresh,canConfigure,loading,approvals.contains(day),approvals.contains(day.minusWeeks(52)));
    }
    private Set<LocalDate> approvals(Config c,LocalDate start,LocalDate end){
        if(c==null)return Set.of();
        return new HashSet<>(db.query("SELECT business_date FROM manager_toast_empty_days WHERE location_id=? AND restaurant_guid=? AND ((business_date BETWEEN ? AND ?) OR (business_date BETWEEN ? AND ?))",
            (r,n)->date(r,"business_date"),c.locationId(),c.restaurant(),start,end,start.minusWeeks(52),end.minusWeeks(52)));
    }
    public SalesView get(long locationId,LocalDate day){
        validateReadDay(day);validateLocation(locationId,false);Config c=config(locationId,false);
        return view(c,saved(locationId,day),day,approvals(c,day,day));
    }
    public List<SalesView> period(long location,LocalDate start){
        validateReadDay(start);if(start.getDayOfWeek()!=DayOfWeek.MONDAY)throw status(HttpStatus.BAD_REQUEST,"El período empieza un lunes.");
        validateReadDay(start.plusDays(13));validateLocation(location,false);Config c=config(location,false);
        Map<LocalDate,Saved> rows=new HashMap<>();
        db.query(SALES+" AND business_date BETWEEN ? AND ?",SAVED_ROW,location,start,start.plusDays(13)).forEach(s->rows.put(s.date(),s));
        List<SalesView> result=new ArrayList<>(14);Set<LocalDate> approvals=approvals(c,start,start.plusDays(13));
        for(int i=0;i<14;i++){LocalDate day=start.plusDays(i);result.add(view(c,rows.get(day),day,approvals));}
        return List.copyOf(result);
    }
    public ConfigView configuration(long location){
        requireAdmin();validateLocation(location,false);return configView(config(location,false));
    }
    private void requireAdmin(){
        if(!externalAllowed()||!admin())throw status(HttpStatus.FORBIDDEN,"Configuración Toast solo para administración de este local.");
    }
    private ConfigView configView(Config c){
        return new ConfigView(c!=null,c==null?"":c.restaurant(),c!=null&&c.auto(),scheduling,secrets.available(),
            c==null?calendar.today():c.first(),c==null?null:c.last(),c==null?0:c.revision(),busy(c));
    }
    public ConfigView configure(long location,ConfigInput input){
        requireAdmin();
        if(input==null||input.autoEnabled()==null||input.firstDay()==null||input.revision()==null)
            throw status(HttpStatus.BAD_REQUEST,"Completa la configuración Toast.");
        LocalDate first=input.firstDay();
        if(first.isAfter(calendar.today()))
            throw status(HttpStatus.BAD_REQUEST,"La primera jornada no puede ser futura.");
        String restaurant;
        try{restaurant=guid(input.restaurantGuid());}catch(Hold ex){throw status(HttpStatus.BAD_REQUEST,"ID de restaurante Toast inválido.");}
        if(!secrets.available())throw status(HttpStatus.CONFLICT,"Falta configurar la clave de cifrado Toast.");
        try{return tx.execute(s->{
            validateLocation(location,true);
            Config old=config(location,true);
            if(input.revision()!=(old==null?0:old.revision()))throw status(HttpStatus.CONFLICT,"La configuración cambió; actualiza antes de guardar.");
            if(busy(old))throw status(HttpStatus.CONFLICT,"Hay una actualización en curso.");
            if((old==null||!old.first().equals(first))&&first.isBefore(calendar.today().minusDays(14)))
                throw status(HttpStatus.BAD_REQUEST,"La primera jornada nueva debe estar dentro de los últimos 14 días.");
            if(old!=null&&old.last()!=null&& !old.first().equals(first))throw status(HttpStatus.CONFLICT,"El inicio de arrastre ya se confirmó; no se puede cambiar.");
            boolean providerChanged=old!=null&&!old.restaurant().equals(restaurant);
            if(providerChanged&&(db.queryForObject("SELECT COUNT(*) FROM manager_toast_sales WHERE location_id=?",Long.class,location)>0
                    ||db.queryForObject("SELECT COUNT(*) FROM manager_toast_empty_days WHERE location_id=?",Long.class,location)>0))
                throw status(HttpStatus.CONFLICT,"El ID Toast no puede cambiar si ya existen ventas; revisar migración.");
            // Duplicate mapping within a tenant is rejected; no unrelated credential lookup.
            Long duplicates=db.queryForObject("SELECT COUNT(*) FROM manager_toast_configs WHERE restaurant_guid=? AND location_id<>?",Long.class,restaurant,location);
            if(duplicates!=null&&duplicates>0)throw status(HttpStatus.CONFLICT,"Este restaurante Toast ya está vinculado a otro local.");
            boolean supplied=input.clientId()!=null&&!input.clientId().isBlank()||input.clientSecret()!=null&&!input.clientSecret().isBlank();
            String cipher;
            if(old==null||providerChanged||supplied){
                if(!credential(input.clientId())||!credential(input.clientSecret()))throw status(HttpStatus.BAD_REQUEST,"Introduce ambos valores de credenciales Toast válidos.");
                try{cipher=secrets.encrypt(new ToastSecretBox.Credentials(input.clientId(),input.clientSecret()),company(),location,restaurant);}
                catch(Hold e){throw status(HttpStatus.CONFLICT,e.getMessage());}
            }else cipher=old.cipher();
            if(old==null)db.update("INSERT INTO manager_toast_configs(location_id,restaurant_guid,credential_cipher,auto_enabled,first_day,revision) VALUES(?,?,?,?,?,1)",
                location,restaurant,cipher,input.autoEnabled(),first);
            else db.update("UPDATE manager_toast_configs SET restaurant_guid=?,credential_cipher=?,auto_enabled=?,first_day=?,revision=revision+1,lease_token=NULL,lease_until=NULL,last_error=NULL WHERE location_id=?",
                restaurant,cipher,input.autoEnabled(),first,location);
            return configView(config(location,false));
        });}catch(org.springframework.dao.DataIntegrityViolationException e){
            throw status(HttpStatus.CONFLICT,"La configuración Toast cambió o el restaurante ya está vinculado.");
        }
    }
    private static boolean credential(String value){return value!=null&&!value.isBlank()&&value.length()<=256&&value.chars().allMatch(c->c>=33&&c<=126);}

    // On-demand availability is not tied to cutoff. A confirmed report never gets silently replaced.
    public EmptyView confirmEmpty(long location,EmptyInput input){
        requireAdmin();
        if(input==null||input.date()==null||!Boolean.TRUE.equals(input.confirmed()))
            throw status(HttpStatus.BAD_REQUEST,"Confirma explícitamente que verificaste la ausencia de pedidos en Toast Web.");
        validateReadDay(input.date());
        if(calendar.now().isBefore(cutoff(input.date())))throw status(HttpStatus.BAD_REQUEST,"No se confirma una jornada vacía antes de su corte.");
        String reason=input.reason()==null?"":input.reason().strip();
        if(reason.length()<15||reason.length()>250||reason.chars().anyMatch(Character::isISOControl))
            throw status(HttpStatus.BAD_REQUEST,"Registra un motivo de 15–250 caracteres, sin datos de clientes.");
        return tx.execute(s->{
            if(!companyActive())throw status(HttpStatus.FORBIDDEN,"La empresa no está activa.");
            validateLocation(location,false);Config c=config(location,true);
            if(c==null)throw status(HttpStatus.CONFLICT,"Configura Toast para este local.");
            if(busy(c))throw status(HttpStatus.CONFLICT,"Ya hay una lectura de Toast en curso; espera antes de conciliar.");
            var old=db.query("SELECT business_date,actor,reason,confirmed_at FROM manager_toast_empty_days WHERE location_id=? AND restaurant_guid=? AND business_date=?",
                (r,n)->new EmptyView(date(r,"business_date"),r.getString("actor"),r.getString("reason"),instant(r,"confirmed_at")),
                location,c.restaurant(),input.date()).stream().findFirst();
            if(old.isPresent())return old.get(); // Immutable operator evidence, idempotent on retry.
            var auth=SecurityContextHolder.getContext().getAuthentication();var scope=TenantContext.current();
            String actor=scope==null?auth.getName():scope.actor();
            if(actor==null||actor.isBlank()||actor.length()>180)throw status(HttpStatus.FORBIDDEN,"Identidad de operador no verificable.");
            Instant now=calendar.now();
            db.update("INSERT INTO manager_toast_empty_days(location_id,restaurant_guid,business_date,actor,reason,confirmed_at) VALUES(?,?,?,?,?,?)",
                location,c.restaurant(),input.date(),actor,reason,stamp(now));
            return new EmptyView(input.date(),actor,reason,now);
        });
    }
    public SalesView refresh(long location,LocalDate day){
        validateReadDay(day);
        if(day.isAfter(calendar.today()))throw status(HttpStatus.BAD_REQUEST,"Aún no empezó la jornada.");
        if(!externalAllowed())throw status(HttpStatus.FORBIDDEN,"Lecturas Toast deshabilitadas en demo o soporte.");
        Claim claim=claim(location,day,false);
        if(claim!=null)run(claim,true);
        return get(location,day);
    }
    private Claim claim(long location,LocalDate day,boolean automatic){
        return tx.execute(s->{
            validateLocation(location,false);
            if(!companyActive()){if(automatic)return null;throw status(HttpStatus.FORBIDDEN,"La empresa no está activa.");}
            Config c=config(location,true);
            if(c==null||!secrets.available()){
                if(automatic)return null;throw status(HttpStatus.CONFLICT,"Configura Toast para este local.");
            }
            if(automatic&&(!c.auto()||!scheduling))return null;
            Saved existing=saved(location,day);
            if(existing!=null&&"FINAL".equals(existing.status()))return null;
            if(busy(c)){if(automatic)return null;throw status(HttpStatus.CONFLICT,"Ya hay una lectura de Toast en curso.");}
            Instant now=calendar.now();
            if(c.attempt()!=null&&now.isBefore(c.attempt().plusSeconds(automatic?300:10))
                    &&(!automatic||day.equals(c.attemptDay())&&!c.attempt().isBefore(cutoff(day)))){
                if(automatic)return null;throw status(HttpStatus.TOO_MANY_REQUESTS,"Espera unos segundos antes de repetir la lectura.");
            }
            boolean next=day.equals(c.next()), eligible=!now.isBefore(cutoff(day));
            if(automatic&&(!next||!eligible))return null;
            String token=UUID.randomUUID().toString();
            db.update("UPDATE manager_toast_configs SET lease_token=?,lease_until=?,last_attempt=?,last_attempt_day=?,last_error=NULL WHERE location_id=?",
                token,stamp(now.plusSeconds(150)),stamp(now),day,location);
            return new Claim(c,token,day,next&&eligible,next);
        });
    }
    private void run(Claim claim,boolean interactive){
        try {
            if(Thread.currentThread().isInterrupted())throw new Hold("Lectura Toast interrumpida.");
            Config c=claim.config();
            var token=secrets.decrypt(c.cipher(),company(),c.locationId(),c.restaurant());
            Source client=source.open(c.restaurant(),token);
            Set<LocalDate> empty=approvals(c,claim.day(),claim.day());
            Result result=calculate(client,claim.day(),claim.useLedger()?new StoredLedger(c.locationId()):EMPTY_LEDGER,empty::contains);
            publish(claim,result);
        } catch(Exception e){
            String reason=e instanceof Hold?e.getMessage():"No se pudo completar la lectura Toast; los datos anteriores se conservan.";
            // Persist only the predefined, non-sensitive failure descriptions.
            try{tx.executeWithoutResult(s->db.update("UPDATE manager_toast_configs SET lease_token=NULL,lease_until=NULL,last_error=? WHERE location_id=? AND lease_token=?",
                reason,claim.config().locationId(),claim.token()));}catch(RuntimeException ignored){/* durable lease expires; no write can be acknowledged */}
            if(interactive)throw status(HttpStatus.BAD_GATEWAY,reason);
        }
    }

    /** A lightweight scheduling candidate, never a credential or a durable claim. */
    public record DueReport(long locationId,LocalDate day) {}

    /** Read candidates under the current tenant scope. No HTTP, lease acquisition or credential loading. */
    public List<DueReport> dueReportsForTenant(){
        if(!scheduling||!externalAllowed()||!secrets.available())return List.of();
        Instant now=calendar.now();
        return db.query("SELECT location_id,first_day,final_day,lease_token,lease_until,last_attempt,last_attempt_day "
            +"FROM manager_toast_configs WHERE auto_enabled=true ORDER BY location_id",(r,n)->{
            LocalDate last=date(r,"final_day"),day=last==null?date(r,"first_day"):last.plusDays(1);
            Instant cut=cutoff(day),lease=instant(r,"lease_until"),attempt=instant(r,"last_attempt");
            if(now.isBefore(cut)||(r.getString("lease_token")!=null&&lease!=null&&now.isBefore(lease)))return null;
            if(attempt!=null&&day.equals(date(r,"last_attempt_day"))&&!attempt.isBefore(cut)
                    &&now.isBefore(attempt.plusSeconds(300)))return null;
            return new DueReport(r.getLong("location_id"),day);
        }).stream().filter(Objects::nonNull).toList();
    }

    /** Called by one scoped worker. Stale candidates cannot advance the newly eligible day. */
    public void runScheduledReport(DueReport due){
        if(Thread.currentThread().isInterrupted()||!scheduling||!externalAllowed()||!secrets.available())return;
        Claim claim=claim(due.locationId(),due.day(),true);
        if(claim!=null)run(claim,false);
    }
    private void publish(Claim claim,Result result){
        tx.executeWithoutResult(s->{
            long location=claim.config().locationId();
            if(!companyActive())throw new Hold("Empresa no activa; no se publicaron ventas.");
            Config c=config(location,true);
            if(c==null||!Objects.equals(c.token(),claim.token())||!busy(c)||c.revision()!=claim.config().revision())
                throw new Hold("La lectura caducó o cambió la configuración; reintentar.");
            if(claim.finals()&&!c.next().equals(claim.day()))throw new Hold("La secuencia de cierre cambió; reintentar.");
            Saved old=saved(location,claim.day());
            if(old!=null&&"FINAL".equals(old.status()))throw new Hold("La jornada ya está confirmada.");
            String state=claim.finals()?"FINAL":"PROVISIONAL";
            Object[] values={state,result.today().foodMoney(),result.today().totalMoney(),result.prior().foodMoney(),result.prior().totalMoney(),
                stamp(calendar.now()),result.pending(),result.carried(),result.missing(),result.duplicates(),result.historicalPending(),
                Math.addExact(result.today().unknown(),result.prior().unknown()),location,claim.day()};
            if(old==null)db.update("INSERT INTO manager_toast_sales(status,today_food,today_total,prior_food,prior_total,updated_at,pending_checks,carried_checks,missing_checks,duplicate_checks,historical_pending,unknown_categories,location_id,business_date) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)",values);
            else db.update("UPDATE manager_toast_sales SET status=?,today_food=?,today_total=?,prior_food=?,prior_total=?,updated_at=?,pending_checks=?,carried_checks=?,missing_checks=?,duplicate_checks=?,historical_pending=?,unknown_categories=? WHERE location_id=? AND business_date=?",values);
            if(claim.finals()){
                persistReceipts(location,claim.day(),result.transitions());
                db.update("UPDATE manager_toast_configs SET final_day=?,lease_token=NULL,lease_until=NULL,last_error=NULL WHERE location_id=?",claim.day(),location);
            }else db.update("UPDATE manager_toast_configs SET lease_token=NULL,lease_until=NULL,last_error=NULL WHERE location_id=?",location);
        });
    }
    private void persistReceipts(long location,LocalDate day,List<Transition> rows){
        var previous=new StoredLedger(location).lookup(rows.stream().map(Transition::key).collect(java.util.stream.Collectors.toSet()));
        List<Object[]> inserts=new ArrayList<>(),updates=new ArrayList<>();
        for(Transition t:rows){
            LocalDate published=t.state().equals("PENDING")?null:day;
            Receipt old=previous.get(t.key());
            if(old==null)inserts.add(new Object[]{location,t.key(),t.origin(),t.state(),published});
            else {
                if(!"PENDING".equals(old.state())||!old.origin().equals(t.origin())||"PENDING".equals(t.state()))
                    throw new Hold("Recibo de check ya confirmado o incompatible.");
                updates.add(new Object[]{t.state(),published,location,t.key()});
            }
        }
        if(!inserts.isEmpty())db.batchUpdate("INSERT INTO manager_toast_receipts(location_id,check_key,origin_date,status,published_date) VALUES(?,?,?,?,?)",inserts);
        if(!updates.isEmpty()){
            int[] counts=db.batchUpdate("UPDATE manager_toast_receipts SET status=?,published_date=? WHERE location_id=? AND check_key=? AND status='PENDING'",updates);
            for(int count:counts)if(count!=1&&count!=Statement.SUCCESS_NO_INFO)throw new Hold("El recibo pendiente cambió durante el cierre.");
        }
    }
    private final class StoredLedger implements Ledger {
        private final long location;
        private final RowMapper<Receipt> map=(r,n)->new Receipt(r.getString("check_key"),date(r,"origin_date"),r.getString("status"));
        StoredLedger(long location){this.location=location;}
        public List<Receipt> pending(){
            return db.query("SELECT check_key,origin_date,status FROM manager_toast_receipts WHERE location_id=? AND status='PENDING' ORDER BY origin_date,check_key LIMIT 5001",map,location);
        }
        public Map<String,Receipt> lookup(Set<String> keys){
            var list=new ArrayList<>(keys);Map<String,Receipt> result=new HashMap<>();
            for(int i=0;i<list.size();i+=500){
                var batch=list.subList(i,Math.min(list.size(),i+500));Object[] args=new Object[batch.size()+1];args[0]=location;
                for(int j=0;j<batch.size();j++)args[j+1]=batch.get(j);
                String placeholders=String.join(",",Collections.nCopies(batch.size(),"?"));
                db.query("SELECT check_key,origin_date,status FROM manager_toast_receipts WHERE location_id=? AND check_key IN ("+placeholders+")",map,args)
                    .forEach(r->result.put(r.key(),r));
            }
            return result;
        }
    }
}
