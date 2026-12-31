package com.barstock.managersnotes;

import com.barstock.demo.WorkspaceDataSource;
import com.barstock.model.BarLocation;
import com.barstock.model.ManagersNote;
import com.barstock.model.TipEmployee;
import com.barstock.repository.TipEmployeeRepository;
import com.barstock.tenant.EmployeeAccounts;
import com.barstock.repository.BarLocationRepository;
import com.barstock.repository.ManagersNoteRepository;
import com.barstock.repository.UserRepository;
import com.barstock.service.BusinessCalendar;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.time.Instant;
import java.time.DayOfWeek;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import static com.barstock.managersnotes.ManagersNoteView.*;

@Service
public class ManagersNoteService {
    private static final List<String> SECTIONS=List.of("OPENING","CLOSING","KITCHEN");
    private static final List<Task> TASKS=List.of(
        new Task("OPENING_WALK","Opening walk: lights, broken, dirty or missing items","DAILY"),
        new Task("FIRE_ESCAPES","Check fire escapes and sign book","DAILY"),
        new Task("BOOKINGS_PLAN","Daily bookings sheet and pub plan (sections, bar cover, runner, breaks)","DAILY"),
        new Task("OUTSIDE","Check outside canopy and clear clutter","DAILY"),
        new Task("RESERVATIONS","Reservation signs on tables","DAILY"),
        new Task("SPORT","Daily sport on televisions or queued","DAILY"),
        new Task("MUSIC_LIGHTING","Music and lighting at appropriate level","DAILY"),
        new Task("SERVICE_SETUP","Organise for service: dates, cocktail setup, fruit, fridge stock","DAILY"),
        new Task("TILLS","Tills counted","CLOSING"),
        new Task("SAFE","Safe counted","CLOSING"),
        new Task("CC_TIPS","Credit card tip sheet filled","CLOSING"),
        new Task("CASH_TIPS","Cash tip sheet filled","CLOSING"),
        new Task("LODGEMENT","Weekly lodgement sheet filled","CLOSING"),
        new Task("CASH_BAGGED","Aprobation of Daily Hs","CLOSING")
    );
    private record Task(String key,String label,String category){}
    private record Actor(String name,String initials,Long userId){}
    public record Content(List<SectionView> sections,List<ChecklistView> checklist){}
    public record NoteInput(@NotBlank @Size(max=36) String id,@NotBlank @Size(max=1000) String text){}
    public record SectionInput(@NotBlank @Size(max=12) String key,@NotNull @Size(max=120) String responsible,
            @NotNull @Size(max=20) List<@NotNull @Valid NoteInput> notes){}
    public record TaskAssignmentInput(@NotBlank @Size(max=40) String key,@NotNull @Positive Long managerId){}
    public record SaveInput(@NotNull @PositiveOrZero Long revision,@NotNull @Size(min=3,max=3) List<@NotNull @Valid SectionInput> sections,
            @NotNull @Size(max=14) List<@NotBlank @Size(max=40) String> completedTasks,
            @Size(max=14) List<@NotNull @Valid TaskAssignmentInput> taskAssignments){
        public SaveInput(Long revision,List<SectionInput> sections,List<String> completedTasks){this(revision,sections,completedTasks,null);}
    }
    public record FinalizeInput(@NotNull @Positive Long revision){}
    public record LocationView(Long id,String name){}
    public record ManagerOption(Long id,String name,String initials){}
    public record DaySummary(Long id,LocalDate date,String state,long revision,int completedTasks){}
    public record PeriodView(Long locationId,LocalDate startDate,LocalDate today,List<DaySummary> days){}
    private final BarLocationRepository locations;
    private final ManagersNoteRepository reports;
    private final BusinessCalendar calendar;
    private final ObjectMapper json;
    private final UserRepository users;
    private final WorkspaceDataSource workspace;
    private final TipEmployeeRepository employees;
    private final EmployeeAccounts employeeAccounts;
    public ManagersNoteService(BarLocationRepository locations,ManagersNoteRepository reports,BusinessCalendar calendar,ObjectMapper json,UserRepository users,WorkspaceDataSource workspace,TipEmployeeRepository employees,EmployeeAccounts employeeAccounts){
        this.locations=locations;this.reports=reports;this.calendar=calendar;this.json=json;this.users=users;this.workspace=workspace;this.employees=employees;this.employeeAccounts=employeeAccounts;
    }

    @Transactional(readOnly=true)
    public List<LocationView> locations(){return locations.findAllByOrderByNameAscIdAsc().stream().map(l->new LocationView(l.getId(),l.getName())).toList();}

    /** Scoped directory: Management is the employee sector, independent of tip team or login role. */
    @Transactional(readOnly=true)
    public List<ManagerOption> managers(){return employees.findAllBySectorAndActiveTrueOrderByNameAscIdAsc(TipEmployee.Sector.MANAGERS)
            .stream().map(ManagersNoteService::managerOption).toList();}

    @Transactional(readOnly=true)
    public PeriodView period(Long locationId,LocalDate start){
        dateValid(start);if(start.getDayOfWeek()!=DayOfWeek.MONDAY)throw bad("Selecciona un lunes para el periodo.");
        requireLocation(locationId,false);
        var summaries=reports.findByLocationIdAndDateBetweenOrderByDateAsc(locationId,start,start.plusDays(13)).stream()
            .map(r->new DaySummary(r.getId(),r.getDate(),r.getState(),r.getRevision(),(int)read(r).checklist().stream().filter(ChecklistView::completed).count())).toList();
        return new PeriodView(locationId,start,calendar.today(),summaries);
    }

    /** Read path for PDF and UI. Missing report is a blank, unsaved draft, not a row. */
    @Transactional(readOnly=true)
    public ManagersNoteView get(Long locationId,LocalDate date){
        dateValid(date);var location=requireLocation(locationId,false);
        return reports.findByLocationIdAndDate(locationId,date).map(r->view(location,r,read(r)))
            .orElseGet(()->blankView(location,date));
    }

    @Transactional
    public ManagersNoteView save(Long locationId,LocalDate date,SaveInput input){
        editableDate(date);
        // Match employee lifecycle lock order: company before location/employee. This prevents a
        // new assignment from racing a manager's deactivation or department change in live SaaS.
        if(input.taskAssignments()!=null)employeeAccounts.lockCompany();
        // Serialize creates AND edits using the scoped location row. No competing inserts on a lost response.
        var location=requireLocation(locationId,true);
        var existing=reports.findByLocationIdAndDate(locationId,date);
        if(existing.isPresent()&&existing.get().getState().equals("FINALIZED"))throw conflict("El informe ya está finalizado.");
        var stored=existing.map(this::read).orElseGet(ManagersNoteService::blank);
        var prior=refreshDraftLabels(stored);
        var next=merge(prior,input);
        long revision=existing.map(ManagersNote::getRevision).orElse(0L);
        // An identical retry of the previous revision is harmless; a differing stale draft never overwrites newer edits.
        if(input.revision()!=revision){
            if(existing.isPresent()&&input.revision()==revision-1&&next.equals(prior))return view(location,existing.get(),prior);
            throw conflict("El informe cambió. Recarga para revisar los datos antes de guardar.");
        }
        if(existing.isPresent()&&next.equals(stored))return view(location,existing.get(),prior);
        var report=existing.orElseGet(()->new ManagersNote(locationId,location.getName(),date,encode(prior)));
        report.edit(encode(next));
        return view(location,reports.saveAndFlush(report),next);
    }

    @Transactional
    public ManagersNoteView finalizeReport(Long locationId,LocalDate date,FinalizeInput input){
        editableDate(date);var location=requireLocation(locationId,true);
        var report=reports.findByLocationIdAndDate(locationId,date).orElseThrow(()->conflict("Guarda primero el borrador."));
        if(report.getState().equals("FINALIZED")){
            if(input.revision()==report.getRevision()||input.revision()==report.getRevision()-1)return view(location,report,read(report));
            throw conflict("El informe cambió. Recarga el informe finalizado.");
        }
        if(input.revision()!=report.getRevision())throw conflict("El informe cambió. Recarga antes de finalizar.");
        report.finalizeReport(actor().name(),calendar.now(),encode(refreshDraftLabels(read(report))));
        return view(location,reports.saveAndFlush(report),read(report));
    }

    private BarLocation requireLocation(Long id,boolean lock){
        if(id==null||id<1)throw bad("Localización inválida.");
        return (lock?locations.lockById(id):locations.findById(id)).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Localización no encontrada."));
    }
    private static void dateValid(LocalDate date){if(date==null||date.getYear()<2000||date.getYear()>2100)throw bad("Fecha inválida.");}
    private void editableDate(LocalDate date){dateValid(date);if(date.isAfter(calendar.today()))throw bad("No se puede editar un día futuro.");}
    private static ResponseStatusException bad(String message){return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);}
    private static ResponseStatusException conflict(String message){return new ResponseStatusException(HttpStatus.CONFLICT,message);}
    private static Content blank(){
        return new Content(SECTIONS.stream().map(k->new SectionView(k,"",List.of())).toList(),TASKS.stream()
            .map(t->new ChecklistView(t.key(),t.label(),t.category(),false,null,null,null)).toList());
    }
    private static ManagersNoteView blankView(BarLocation l,LocalDate date){var c=blank();return new ManagersNoteView(null,l.getId(),l.getName(),date,0,"DRAFT",c.sections(),c.checklist(),null,null);}
    private static ManagersNoteView view(BarLocation l,ManagersNote r,Content c){return new ManagersNoteView(r.getId(),l.getId(),r.getLocationName(),r.getDate(),r.getRevision(),r.getState(),c.sections(),("DRAFT".equals(r.getState())?refreshDraftLabels(c):c).checklist(),r.getFinalizedBy(),r.getFinalizedAt());}
    // Present the renamed task in drafts, preserving its stable key and original attribution.
    // Finalized snapshots never pass through this projection; finalizing a draft writes its new label.
    private static Content refreshDraftLabels(Content content){
        return new Content(content.sections(),content.checklist().stream().map(c->{
            if(!"CASH_BAGGED".equals(c.key())||"Aprobation of Daily Hs".equals(c.label()))return c;
            return new ChecklistView(c.key(),"Aprobation of Daily Hs",c.category(),c.completed(),c.author(),c.initials(),
                c.completedAt(),c.managerId(),c.managerName(),c.managerInitials(),c.recordedById());
        }).toList());
    }
    private Content read(ManagersNote r){
        try{return json.readValue(r.getContent(),Content.class);}catch(JsonProcessingException e){throw new IllegalStateException("Managers Notes content invalid",e);}
    }
    private String encode(Content c){try{return json.writeValueAsString(c);}catch(JsonProcessingException e){throw new IllegalStateException("Managers Notes content unavailable",e);}}

    private Content merge(Content prior,SaveInput input){
        var actor=actor();Instant now=calendar.now();
        Map<String,SectionInput> byKey=new HashMap<>();
        for(var s:input.sections())if(!SECTIONS.contains(s.key())||byKey.put(s.key(),s)!=null)throw bad("Secciones duplicadas o inválidas.");
        if(byKey.size()!=SECTIONS.size())throw bad("Las tres secciones son obligatorias.");
        var existing=prior.sections().stream().collect(Collectors.toMap(SectionView::key,Function.identity()));
        List<SectionView> sections=new ArrayList<>();Set<String> ids=new HashSet<>();
        for(String key:SECTIONS){
            var s=byKey.get(key);var previous=existing.get(key).notes().stream().collect(Collectors.toMap(NoteView::id,Function.identity()));
            List<NoteView> notes=new ArrayList<>();
            for(var n:s.notes()){
                String id;
                try{id=UUID.fromString(n.id()).toString();}catch(IllegalArgumentException ex){throw bad("Identificador de nota inválido.");}
                if(!id.equalsIgnoreCase(n.id())||!ids.add(id))throw bad("Identificador de nota duplicado o inválido.");
                String value=clean(n.text(),1000,true);
                if(value.isBlank())throw bad("La nota no puede estar vacía.");
                var saved=previous.get(id);
                notes.add(saved!=null&&saved.text().equals(value)?saved:new NoteView(id,value,actor.name(),actor.initials(),now));
            }
            sections.add(new SectionView(key,clean(s.responsible(),120,false),List.copyOf(notes)));
        }
        var completed=new HashSet<>(input.completedTasks());
        if(completed.size()!=input.completedTasks().size()||!TASKS.stream().map(Task::key).collect(Collectors.toSet()).containsAll(completed))throw bad("Checklist inválido.");
        boolean modern=input.taskAssignments()!=null;
        Map<String,Long> selected=new HashMap<>();
        if(modern)for(var a:input.taskAssignments()){
            if(!completed.contains(a.key())||selected.put(a.key(),a.managerId())!=null)throw bad("Asignaciones de checklist inválidas.");
        }
        var checksByKey=prior.checklist().stream().collect(Collectors.toMap(ChecklistView::key,Function.identity()));
        // Resolve only actual new/replaced assignments. A saved ID keeps its name/initials/time
        // even if its employee was later renamed, deactivated or moved out of Management.
        var needed=new TreeSet<Long>();
        for(var t:TASKS){var id=selected.get(t.key());if(id!=null&&(!checksByKey.get(t.key()).completed()||!Objects.equals(id,checksByKey.get(t.key()).managerId())))needed.add(id);}
        Map<Long,ManagerOption> managers=new HashMap<>();
        for(Long id:needed){
            var employee=employees.findLockedById(id).filter(e->e.isActive()&&e.getSector()==TipEmployee.Sector.MANAGERS)
                .orElseThrow(()->bad("Selecciona un empleado activo de Management para la tarea."));
            managers.put(id,managerOption(employee));
        }
        List<ChecklistView> checklist=TASKS.stream().map(t->{
            var existingCheck=checksByKey.get(t.key());boolean done=completed.contains(t.key());Long id=selected.get(t.key());
            if(!done){
                // Older clients cannot silently discard a new explicit manager selection.
                if(!modern&&existingCheck.completed())throw conflict("Recarga la versión actual para cambiar las iniciales del checklist.");
                return existingCheck.completed()?new ChecklistView(t.key(),t.label(),t.category(),false,null,null,null):existingCheck;
            }
            if(id!=null){
                if(existingCheck.completed()&&Objects.equals(id,existingCheck.managerId()))return existingCheck;
                var manager=managers.get(id);
                return new ChecklistView(t.key(),t.label(),t.category(),true,actor.name(),actor.initials(),now,
                    manager.id(),manager.name(),manager.initials(),actor.userId());
            }
            if(existingCheck.completed()&&(!modern||existingCheck.managerId()==null))return existingCheck;
            // Older payloads can preserve historical completion, but cannot create new actor-only checks.
            throw bad("Selecciona las iniciales de Management para cada tarea completada.");
        }).toList();
        return new Content(List.copyOf(sections),checklist);
    }
    private static String clean(String value,int max,boolean multiline){
        String result=value.strip();
        if(result.length()>max||result.codePoints().anyMatch(c->Character.isISOControl(c)&&!(multiline&&(c=='\n'||c=='\r'||c=='\t'))))throw bad("Texto inválido.");
        return result;
    }
    private static String initials(String name){
        return Arrays.stream(name.split("\\s+")).filter(s->!s.isBlank()).limit(3).map(s->s.substring(0,s.offsetByCodePoints(0,1)))
                .collect(Collectors.joining()).toUpperCase(Locale.ROOT);
    }
    private static ManagerOption managerOption(TipEmployee employee){
        // A historical employee name may contain control whitespace; display a bounded safe snapshot.
        String name=employee.getName().replaceAll("[\\p{Cntrl}]"," ").strip();
        if(name.isBlank())name="Empleado #"+employee.getId();
        return new ManagerOption(employee.getId(),name,initials(name));
    }
    private Actor actor(){
        var auth=SecurityContextHolder.getContext().getAuthentication();
        if(auth==null||!auth.isAuthenticated())throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Inicia sesión.");
        var user=workspace.isDemo()?Optional.<com.barstock.model.AppUser>empty():users.findByEmail(auth.getName());
        String name=workspace.isDemo()?"Cuenta de prueba":user.map(u->u.getName()).orElse("Usuario de BarStock");
        // Actor is the account that saved the report, not a manager inferred from the submitted ID.
        name=clean(name,120,false);if(name.isBlank())name="Usuario de BarStock";
        return new Actor(name,initials(name),user.map(u->u.getId()).orElse(null));
    }
}
