package com.barstock.demo;

import com.barstock.api.ApiController;
import com.barstock.api.GeneralLaborController;
import com.barstock.api.MenuRecipeController;
import com.barstock.api.SalesReportController;
import com.barstock.api.ShiftController;
import com.barstock.api.PlannedShiftController;
import com.barstock.api.TipController;
import com.barstock.model.AppUser;
import com.barstock.model.LaborTarget;
import com.barstock.model.SalesReport;
import com.barstock.model.Supplier;
import com.barstock.model.SupplierInvoice;
import com.barstock.model.TipEmployee;
import com.barstock.repository.UserRepository;
import com.barstock.service.BusinessCalendar;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/admin/test-data")
public class DemoDataController {
    private static final String SAMPLE_USER = "equipo.demo@example.invalid";
    // Children before parents. No TRUNCATE, no CASCADE, no operation on the live schema.
    private static final List<String> TABLES = List.of(
        "tip_hours", "tip_day", "planned_shifts", "shift_entries", "tip_period", "tip_employee", "labor_targets",
        "sales_recipe_links", "sales_item_recipes", "sales_reports", "menu_recipes", "stock_movements",
        "manager_toast_empty_days", "manager_note_mail_deliveries", "manager_note_mail_documents", "manager_note_mail_config",
        "manager_toast_receipts", "manager_toast_sales", "manager_toast_configs", "purchase_orders", "managers_notes", "bar_locations", "invoice_payments", "supplier_invoice_items", "supplier_invoices", "product_supplier_skus", "products", "suppliers", "app_users"
    );
    private final WorkspaceDataSource workspace;
    private final JdbcTemplate db;
    private final UserRepository users;
    private final com.barstock.repository.BarLocationRepository locations;
    private final ApiController inventory;
    private final MenuRecipeController recipes;
    private final SalesReportController sales;
    private final GeneralLaborController labor;
    private final ShiftController shifts;
    private final PlannedShiftController plannedShifts;
    private final TipController tips;
    private final BusinessCalendar calendar;
    private final com.barstock.managersnotes.ManagersNoteService managersNotes;

    public DemoDataController(WorkspaceDataSource workspace, JdbcTemplate db, UserRepository users, ApiController inventory,
            MenuRecipeController recipes, SalesReportController sales, GeneralLaborController labor,
            ShiftController shifts, TipController tips, BusinessCalendar calendar, PlannedShiftController plannedShifts, com.barstock.repository.BarLocationRepository locations, com.barstock.managersnotes.ManagersNoteService managersNotes) {
        this.workspace = workspace;
        this.db = db;
        this.users = users;
        this.locations = locations;
        this.inventory = inventory;
        this.recipes = recipes;
        this.sales = sales;
        this.labor = labor;
        this.shifts = shifts;
        this.plannedShifts = plannedShifts;
        this.tips = tips;
        this.calendar = calendar;
        this.managersNotes = managersNotes;
    }

    public record Status(boolean generated) {}

    @GetMapping
    public Status status() {
        workspace.requireDemo();
        return new Status(users.findByEmail(sampleEmail()).isPresent());
    }

    @PostMapping
    @Transactional(rollbackFor = Exception.class)
    public Status generate() throws Exception {
        workspace.requireDemo();
        if (status().generated()) return new Status(true);
        var noteLocation=locations.save(new com.barstock.model.BarLocation("Bar de prueba Centro", "1 Demo Street, Dublin"));
        locations.save(new com.barstock.model.BarLocation("Bar de prueba Norte", "2 Demo Road, Dublin"));
        var today = calendar.today();
        var monday = calendar.weekStart(today);
        var note=new com.barstock.managersnotes.ManagersNoteService.NoteInput("3016eecd-87a2-4c80-a69e-097b317c09da","Preparación de servicio de ejemplo");
        var sections=List.of(new com.barstock.managersnotes.ManagersNoteService.SectionInput("OPENING","Robin Demo",List.of(note)),
            new com.barstock.managersnotes.ManagersNoteService.SectionInput("CLOSING","",List.of()),
            new com.barstock.managersnotes.ManagersNoteService.SectionInput("KITCHEN","Sam Demo",List.of()));


        var brewery = supplier("Cervecería de ejemplo", "pedidos.cerveza@example.invalid");
        var drinks = supplier("Distribución de ejemplo", "pedidos.bebidas@example.invalid");
        var beer = product("BS-DEMO-KEG", "Lager de prueba 30 L", "Cervezas", "keg", 30, null, "1", "345", brewery);
        var gin = product("BS-DEMO-GIN", "Gin de prueba 700 ml", "Destilados", "bottle", null, 700, "2", "64", drinks);
        var tonic = product("BS-DEMO-TONIC", "Tónica de prueba 200 ml", "Sin alcohol", "bottle", null, 200, "8", "4", drinks);
        var syrup = product("BS-DEMO-SYRUP", "Sirope de prueba", "Cócteles", "ml", null, null, "120", "0.06", drinks);
        inventory.createInvoice(new ApiController.InvoiceInput("BS-DEMO-001", brewery.getId(), today.minusWeeks(1),
            SupplierInvoice.Status.PAID, "Factura ficticia", List.of(line(beer, "2", "92"))));
        inventory.createInvoice(new ApiController.InvoiceInput("BS-DEMO-002", drinks.getId(), today,
            SupplierInvoice.Status.PENDING, "Factura ficticia", List.of(line(gin, "7", "22.50"), line(tonic, "10", "0.85"), line(syrup, "1000", "0.02"))));
        inventory.adjustStock(tonic.getId(), new ApiController.StockAdjustment(money("-3"), "Rotura de prueba"));
        recipes.create(new MenuRecipeController.Input("Gin tonic de prueba",
            List.of(new MenuRecipeController.Ingredient(gin.getId(), money("50")), new MenuRecipeController.Ingredient(tonic.getId(), money("200")))));
        recipes.create(new MenuRecipeController.Input("Sour de prueba",
            List.of(new MenuRecipeController.Ingredient(gin.getId(), money("50")), new MenuRecipeController.Ingredient(syrup.getId(), money("20")))));
        report(today.minusWeeks(1), "8", "4000", true);
        report(today, "14", "7000", true);
        report(today.plusDays(1), "6", "3000", false);

        var floor = employee("Alex Demo", TipEmployee.Team.FLOOR, TipEmployee.Sector.BAR, "Bartender", "17.50");
        var kitchen = employee("Sam Demo", TipEmployee.Team.KITCHEN, TipEmployee.Sector.KITCHEN, "Commi Chef", "18.25");
        var manager = employee("Robin Demo", TipEmployee.Team.MANAGER, TipEmployee.Sector.MANAGERS, "FOH Supervisor", "21");
        managersNotes.save(noteLocation.getId(),today,new com.barstock.managersnotes.ManagersNoteService.SaveInput(0L,sections,List.of("OPENING_WALK"),
            List.of(new com.barstock.managersnotes.ManagersNoteService.TaskAssignmentInput("OPENING_WALK",manager.getId()))));
        labor.target(new GeneralLaborController.TargetInput(LaborTarget.PeriodType.WEEK, monday, money("54")));
        labor.target(new GeneralLaborController.TargetInput(LaborTarget.PeriodType.MONTH, today.withDayOfMonth(1), money("216")));
        var period = tips.createPeriod(new TipController.PeriodInput(monday));
        for (int i = 0; i < 7; i++) {
            var date = monday.plusDays(i);
            plannedShifts.create(new PlannedShiftController.Input(floor.getId(), date.atTime(17,0), date.plusDays(1).atTime(0,30), "Plan de prueba", null));
            plannedShifts.create(new PlannedShiftController.Input(kitchen.getId(), date.atTime(12,0), date.atTime(18,0), "Plan de prueba", null));
            shifts.upsert(new ShiftController.Input(floor.getId(), date, money(i < 4 ? "7.5" : "5"), "Turno de prueba"));
            shifts.upsert(new ShiftController.Input(kitchen.getId(), date, money("6"), "Turno de prueba"));
            if (i < 5) shifts.upsert(new ShiftController.Input(manager.getId(), date, money("8"), "Turno de prueba"));
            tips.setDay(period.id(), new TipController.DayInput(date, money(i < 4 ? "28" : "48")));
        }
        tips.importShifts(period.id());
        var user = new AppUser();
        user.setName("Cuenta de ejemplo (sin acceso)"); user.setEmail(sampleEmail());
        var scope=com.barstock.tenant.TenantContext.current(); if(scope!=null)user.setCompanyId(scope.companyId());
        user.setRole("USER"); user.setPasswordHash("disabled"); user.setActive(false);
        users.save(user);
        return new Status(true);
    }

    @DeleteMapping
    @Transactional
    public Status clear() {
        workspace.requireDemo();
        for (var table : TABLES) db.update("DELETE FROM " + WorkspaceDataSource.SCHEMA + "." + table);
        return new Status(false);
    }

    private String sampleEmail(){var scope=com.barstock.tenant.TenantContext.current();return scope==null?SAMPLE_USER:"equipo.demo+"+scope.companyId()+"@example.invalid";}

    private Supplier supplier(String name, String email) {
        var supplier = new Supplier();
        supplier.setName(name); supplier.setEmail(email); supplier.setContactName("Equipo Demo");
        return inventory.createSupplier(supplier);
    }

    private com.barstock.model.Product product(String sku, String name, String category, String unit, Integer kegSize,
            Integer volume, String min, String price, Supplier supplier) {
        return inventory.createProduct(new ApiController.ProductInput(sku, name, category, unit, money(min), money(price),
            supplier.getId(), true, kegSize, List.of(new ApiController.SupplierSkuInput(supplier.getId(), sku)), volume));
    }

    private ApiController.InvoiceLineInput line(com.barstock.model.Product product, String units, String cost) {
        return new ApiController.InvoiceLineInput(product.getId(), null, money(units), money(cost), product.getSku());
    }

    private TipEmployee employee(String name, TipEmployee.Team team, TipEmployee.Sector sector, String position, String wage) {
        return java.util.Objects.requireNonNull(labor.create(new GeneralLaborController.EmployeeInput(name, team, sector, position, null, null, money(wage), true)).getBody()).employee();
    }

    private void report(LocalDate date, String count, String ml, boolean apply) throws Exception {
        var file = new SampleCsv("ventas-prueba-" + date + ".csv",
            ("sku,cantidad_vendida,mililitros_vendidos\nBS-DEMO-KEG," + count + "," + ml + "\nBS-DEMO-GIN,1,700\n").getBytes(StandardCharsets.UTF_8));
        var report = sales.upload(file, SalesReport.Period.DAILY, date, null);
        if (report.status() != SalesReport.Status.READY) throw new IllegalStateException("Test report was rejected: " + report.errors());
        if (apply) sales.apply(report.id());
    }

    private static BigDecimal money(String amount) { return new BigDecimal(amount); }

    private record SampleCsv(String filename, byte[] bytes) implements MultipartFile {
        @Override public String getName() { return "file"; }
        @Override public String getOriginalFilename() { return filename; }
        @Override public String getContentType() { return "text/csv"; }
        @Override public boolean isEmpty() { return bytes.length == 0; }
        @Override public long getSize() { return bytes.length; }
        @Override public byte[] getBytes() { return bytes; }
        @Override public ByteArrayInputStream getInputStream() { return new ByteArrayInputStream(bytes); }
        @Override public void transferTo(File dest) throws IOException { Files.write(dest.toPath(), bytes); }
    }
}
