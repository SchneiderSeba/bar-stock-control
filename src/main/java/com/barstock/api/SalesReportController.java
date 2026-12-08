package com.barstock.api;

import com.barstock.model.*;
import com.barstock.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import jakarta.persistence.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.security.MessageDigest;
import java.time.*;
import java.text.Normalizer;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@RestController @RequestMapping("/api/sales-reports")
public class SalesReportController {
    private final SalesReportRepository reports;
    private final ProductRepository products;
    private final StockMovementRepository movements;
    private final SalesItemRecipeRepository recipes;
    private final MenuRecipeRepository menuRecipes;
    private final SalesRecipeLinkRepository recipeLinks;
    private final ObjectMapper json;
    private final EntityManager em;
    public SalesReportController(SalesReportRepository reports,ProductRepository products,StockMovementRepository movements,SalesItemRecipeRepository recipes,MenuRecipeRepository menuRecipes,SalesRecipeLinkRepository recipeLinks,ObjectMapper json,EntityManager em) {
        this.reports=reports;this.products=products;this.movements=movements;this.recipes=recipes;this.menuRecipes=menuRecipes;this.recipeLinks=recipeLinks;this.json=json;this.em=em;
    }
    public record Line(Long productId,String productName,String sku,BigDecimal sold,BigDecimal soldMl,BigDecimal stockDecrease,String stockUnit,Integer volumeMl,BigDecimal revenuePricePerStockUnit) {}
    public record View(Long id,String fileName,SalesReport.Format format,SalesReport.Period period,LocalDate startDate,LocalDate endDate,SalesReport.Status status,
                       Instant uploadedAt,Instant appliedAt,int rowCount,int productCount,List<Line> lines,List<String> errors) {}
    private View view(SalesReport r) {
        try {
            List<Line> lines=json.readValue(r.linesJson,new TypeReference<List<Line>>(){});
            // Recalculate pending reports created before bottle quantities became the
            // source of truth, so they can be reviewed and applied without re-uploading.
            if(r.status==SalesReport.Status.READY&&(r.format==null||r.format==SalesReport.Format.CSV))lines=lines.stream().map(line->"bottle".equalsIgnoreCase(line.stockUnit())
                ? new Line(line.productId(),line.productName(),line.sku(),line.sold(),line.soldMl(),line.sold().setScale(6,java.math.RoundingMode.HALF_UP),line.stockUnit(),1,line.revenuePricePerStockUnit())
                : line).toList();
            return new View(r.id,r.fileName,r.format==null?SalesReport.Format.CSV:r.format,r.period,r.startDate,r.endDate,r.status,r.uploadedAt,r.appliedAt,r.rowCount,r.productCount,
                lines,json.readValue(r.errorsJson,new TypeReference<List<String>>(){}));
        }
        catch(Exception e){throw new IllegalStateException(e);}
    }
    @GetMapping public List<View> list(){return reports.findAllByOrderByUploadedAtDescIdDesc().stream().map(this::view).toList();}
    @GetMapping("/{id}/file") public org.springframework.http.ResponseEntity<byte[]> file(@PathVariable Long id) {
        SalesReport r=reports.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Reporte inexistente"));
        return org.springframework.http.ResponseEntity.ok().header("Content-Type",r.format==SalesReport.Format.PRODUCT_MIX?"application/zip":"text/csv; charset=UTF-8")
            .header("Content-Disposition",org.springframework.http.ContentDisposition.attachment().filename(r.fileName,StandardCharsets.UTF_8).build().toString())
            .header("Cache-Control","private, no-store").body(r.csvData);
    }
    @PostMapping(consumes="multipart/form-data") @ResponseStatus(HttpStatus.CREATED) @Transactional
    public View upload(@RequestParam MultipartFile file,@RequestParam SalesReport.Period period,@RequestParam LocalDate startDate,@RequestParam(required=false) String recipeLinks) throws Exception {
        if(file.isEmpty()||file.getSize()>2*1024*1024) throw bad("Selecciona un CSV de hasta 2 MB");
        LocalDate end=switch(period){case DAILY -> startDate;case WEEKLY -> startDate.plusDays(6);case MONTHLY -> startDate.withDayOfMonth(1).plusMonths(1).minusDays(1);};
        if(period==SalesReport.Period.MONTHLY) startDate=startDate.withDayOfMonth(1);
        byte[] bytes=file.getBytes();
        String key=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(concat(bytes,(period+":"+startDate).getBytes(StandardCharsets.UTF_8))));
        SalesReport report=reports.findByImportKey(key).orElseGet(SalesReport::new);
        if(report.id!=null&&report.status!=SalesReport.Status.REJECTED) throw new ResponseStatusException(HttpStatus.CONFLICT,"Este archivo ya se cargó para ese período; consulta el historial");
        report.rowCount=0;report.productCount=0;report.uploadedAt=Instant.now();report.csvData=bytes;
        report.format=SalesReport.Format.CSV;report.period=period;report.startDate=startDate;report.endDate=end;report.importKey=key;
        report.fileName=Optional.ofNullable(file.getOriginalFilename()).orElse("ventas.csv").replaceAll(".*[\\\\/]", "");
        if(report.fileName.length()>255)report.fileName=report.fileName.substring(0,255);
        List<String> errors=new ArrayList<>();List<Line> lines=new ArrayList<>();
        Map<String,Long> selectedLinks=new HashMap<>();
        for(SalesRecipeLink link:this.recipeLinks.findAll())selectedLinks.put(link.sku,link.recipeId);
        List<CsvChoice> choices=null;
        if(recipeLinks!=null){
            try{choices=json.readValue(recipeLinks,new TypeReference<List<CsvChoice>>(){});}catch(Exception e){throw bad("Vínculos de recetas inválidos");}
            if(choices==null)throw bad("Vínculos de recetas inválidos");
            selectedLinks.clear();
            for(CsvChoice choice:choices)if(choice==null||choice.sku()==null||choice.sku().isBlank()||choice.sku().length()>255||selectedLinks.containsKey(choice.sku()))throw bad("Vínculos de recetas duplicados o inválidos");else selectedLinks.put(choice.sku(),choice.recipeId());
        }
        try {
            String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString().replaceFirst("^\\uFEFF","");
            List<List<String>> rows=parse(text);
            if(rows.isEmpty())throw bad("El CSV está vacío");
            List<String> headers=rows.get(0).stream().map(this::normalize).toList();
            if(new HashSet<>(headers).size()!=headers.size())throw bad("El CSV tiene encabezados repetidos");
            int sku=column(headers,"sku","codigo","productsku","supplier_sku"),qty=column(headers,"cantidad_vendida","quantity","cantidad","qty","sold");
            int ml=column(headers,"mililitros_vendidos","millilitres_sold","milliliters_sold","ml_sold","ml_vendidos","mililitros","ml");
            if(sku<0||qty<0||ml<0)throw bad("El CSV necesita SKU, cantidad vendida y mililitros vendidos");
            Map<String,Set<Product>> codes=new HashMap<>();
            Map<Long,Product> catalog=new HashMap<>();
            for(Product p:products.findAll()) {
                catalog.put(p.getId(),p);
                codes.computeIfAbsent(p.getSku(),ignored->new HashSet<>()).add(p);
                for(ProductSupplierSku link:p.getSupplierSkus())codes.computeIfAbsent(link.getSku(),ignored->new HashSet<>()).add(p);
            }
            Map<Long,Line> recipeLines=new LinkedHashMap<>();
            Map<Long,BigDecimal> directSold=new HashMap<>(),directMl=new HashMap<>();
            Set<String> seenCodes=new HashSet<>();
            for(int i=1;i<rows.size();i++) {
                List<String> row=rows.get(i); if(row.stream().allMatch(String::isBlank))continue;
                report.rowCount++;
                try {
                    if(row.size()!=headers.size())throw bad("cantidad de columnas incorrecta");
                    String code=row.get(sku).trim();
                    seenCodes.add(code);
                    if(selectedLinks.get(code)!=null){
                        BigDecimal sold=decimal(row.get(qty));if(sold.signum()<0)throw bad("cantidad negativa");
                        addRecipeLines(selectedLinks.get(code),sold,catalog,recipeLines);
                        continue;
                    }
                    Set<Product> matches=codes.getOrDefault(code,Set.of());
                    if(matches.size()!=1)throw bad(matches.isEmpty()?"SKU desconocido: "+code:"SKU ambiguo: "+code+". Usa el SKU interno");
                    Product p=matches.iterator().next();if(!p.isActive())throw bad("producto inactivo: "+code);
                    BigDecimal sold=decimal(row.get(qty));if(sold.signum()<0)throw bad("cantidad negativa");
                    BigDecimal soldMl=decimal(row.get(ml));
                    directSold.merge(p.getId(),sold,BigDecimal::add);directMl.merge(p.getId(),soldMl,BigDecimal::add);
                    int capacity=capacity(p);
                    if(soldMl.scale()>3||soldMl.precision()-soldMl.scale()>12)throw bad("mililitros fuera de rango");
                    BigDecimal revenuePrice="keg".equals(p.getUnit())?p.getSellingPrice().divide(BigDecimal.valueOf(p.getKegSizeLitres()),java.math.MathContext.DECIMAL64):p.getSellingPrice();
                    lines.add(new Line(p.getId(),p.getName(),code,sold,soldMl,BigDecimal.ZERO,"keg".equals(p.getUnit())?"L":p.getUnit(),capacity,revenuePrice));
                }catch(Exception e){if(errors.size()<100)errors.add("Fila "+(i+1)+": "+message(e));}
            }
            if(report.rowCount==0)errors.add("El CSV no contiene ventas");
            if(choices!=null&&!seenCodes.equals(selectedLinks.keySet()))errors.add("Confirma un vínculo o producto directo para cada SKU del CSV");
            // The CSV may repeat products or use several supplier SKUs for one product.
            // Bottles are already reported as units sold; other formats still use the
            // reported millilitres and their configured stock capacity.
            Map<Long,Line> grouped=new LinkedHashMap<>();
            for(Line line:lines) {
                Line old=grouped.get(line.productId());
                if(old==null)grouped.put(line.productId(),line);
                else grouped.put(line.productId(),new Line(line.productId(),line.productName(),Arrays.asList(old.sku().split(" / ",-1)).contains(line.sku())?old.sku():old.sku()+" / "+line.sku(),
                    old.sold().add(line.sold()),old.soldMl().add(line.soldMl()),BigDecimal.ZERO,line.stockUnit(),line.volumeMl(),line.revenuePricePerStockUnit()));
            }
            for(Line recipeLine:recipeLines.values()){
                Line old=grouped.get(recipeLine.productId());
                grouped.put(recipeLine.productId(),old==null?recipeLine:new Line(old.productId(),old.productName(),old.sku(),old.sold().add(recipeLine.sold()),old.soldMl().add(recipeLine.soldMl()),recipeLine.stockDecrease(),old.stockUnit(),old.volumeMl(),old.revenuePricePerStockUnit()));
            }
            lines.clear();
            for(Line line:grouped.values()) {
                BigDecimal directDecrease="bottle".equalsIgnoreCase(line.stockUnit())
                    ? directSold.getOrDefault(line.productId(),BigDecimal.ZERO).setScale(6,java.math.RoundingMode.HALF_UP)
                    : directMl.getOrDefault(line.productId(),BigDecimal.ZERO).divide(BigDecimal.valueOf(line.volumeMl()),6,java.math.RoundingMode.HALF_UP);
                BigDecimal decrease=directDecrease.add(recipeLines.containsKey(line.productId())?recipeLines.get(line.productId()).stockDecrease():BigDecimal.ZERO);
                if(decrease.precision()-decrease.scale()>12)errors.add("Cantidad demasiado grande para "+line.productName());
                lines.add(new Line(line.productId(),line.productName(),line.sku(),line.sold(),line.soldMl(),decrease,line.stockUnit(),line.volumeMl(),line.revenuePricePerStockUnit()));
            }
            Map<Long,BigDecimal> totals=new HashMap<>();lines.forEach(line->totals.merge(line.productId(),line.stockDecrease(),BigDecimal::add));
            report.productCount=totals.size();
            for(Product p:products.findAll())if(totals.getOrDefault(p.getId(),BigDecimal.ZERO).compareTo(p.getStock())>0)errors.add("Stock insuficiente para "+p.getName());
            if(overlap(report))errors.add("Este período se superpone con un reporte ya aplicado");
            if(!recipeLines.isEmpty())report.format=SalesReport.Format.CSV_RECIPE;
        }catch(Exception e){errors.add(message(e));}
        report.status=errors.isEmpty()?SalesReport.Status.READY:SalesReport.Status.REJECTED;
        report.linesJson=json.writeValueAsString(lines);report.errorsJson=json.writeValueAsString(errors);
        if(errors.isEmpty()&&choices!=null)for(CsvChoice choice:choices){
            Optional<SalesRecipeLink> old=this.recipeLinks.findBySku(choice.sku());
            if(choice.recipeId()==null)old.ifPresent(this.recipeLinks::delete);
            else {SalesRecipeLink link=old.orElseGet(SalesRecipeLink::new);link.sku=choice.sku();link.recipeId=choice.recipeId();this.recipeLinks.save(link);}
        }
        return view(reports.save(report));
    }
    public record CsvChoice(String sku,Long recipeId) {}
    public record CsvItem(String sku,String name,BigDecimal sold,Long recipeId,boolean matchesProduct) {}
    public record CsvPreview(List<CsvItem> items) {}
    @PostMapping(value="/csv/preview",consumes="multipart/form-data")
    public CsvPreview previewCsv(@RequestParam MultipartFile file) throws Exception {
        if(file.isEmpty()||file.getSize()>2*1024*1024)throw bad("Selecciona un CSV de hasta 2 MB");
        String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(file.getBytes())).toString().replaceFirst("^\\uFEFF","");
        List<List<String>> rows=parse(text);
        if(rows.isEmpty())throw bad("El CSV está vacío");
        List<String> headers=rows.get(0).stream().map(this::normalize).toList();
        int sku=column(headers,"sku","codigo","productsku","supplier_sku"),qty=column(headers,"cantidad_vendida","quantity","cantidad","qty","sold"),ml=column(headers,"mililitros_vendidos","millilitres_sold","milliliters_sold","ml_sold","ml_vendidos","mililitros","ml");
        int name=column(headers,"nombre_del_item","nombre","item_name","name");
        if(sku<0||qty<0||ml<0)throw bad("El CSV necesita SKU, cantidad vendida y mililitros vendidos");
        Set<String> productCodes=new HashSet<>();
        for(Product p:products.findAll()){productCodes.add(p.getSku());for(ProductSupplierSku link:p.getSupplierSkus())productCodes.add(link.getSku());}
        Map<String,Long> saved=new HashMap<>();for(SalesRecipeLink link:recipeLinks.findAll())saved.put(link.sku,link.recipeId);
        Map<String,CsvItem> found=new LinkedHashMap<>();
        for(int i=1;i<rows.size();i++){
            List<String> row=rows.get(i);if(row.stream().allMatch(String::isBlank))continue;
            if(row.size()!=headers.size())throw bad("Fila "+(i+1)+": cantidad de columnas incorrecta");
            String code=row.get(sku).trim();if(code.isEmpty())throw bad("Fila "+(i+1)+": SKU vacío");
            BigDecimal sold=decimal(row.get(qty));
            CsvItem old=found.get(code);
            found.put(code,new CsvItem(code,name<0?"":row.get(name).trim(),old==null?sold:old.sold().add(sold),saved.get(code),productCodes.contains(code)));
        }
        return new CsvPreview(new ArrayList<>(found.values()));
    }
    public record Component(Long productId,BigDecimal stockUnitsPerSale) {}
    public record Recipe(String itemName,boolean ignored,List<Component> components,Long recipeId) {}
    public record MixItem(String itemName,BigDecimal sold,Recipe recipe) {}
    public record MixPreview(List<MixItem> items) {}

    @PostMapping(value="/product-mix/preview",consumes="multipart/form-data")
    public MixPreview previewProductMix(@RequestParam MultipartFile file) throws Exception {
        List<MixItem> items=productMixItems(mixBytes(file));
        Map<String,Recipe> saved=new HashMap<>();
        for(SalesItemRecipe entry:recipes.findAll())saved.put(entry.itemName,json.readValue(entry.recipeJson,Recipe.class));
        return new MixPreview(items.stream().map(item->new MixItem(item.itemName(),item.sold(),saved.get(item.itemName()))).toList());
    }

    @PostMapping(value="/product-mix",consumes="multipart/form-data") @ResponseStatus(HttpStatus.CREATED) @Transactional
    public View uploadProductMix(@RequestParam MultipartFile file,@RequestParam SalesReport.Period period,
                                 @RequestParam LocalDate startDate,@RequestParam String mappings) throws Exception {
        byte[] bytes=mixBytes(file);
        List<MixItem> items=productMixItems(bytes);
        if(period==SalesReport.Period.MONTHLY)startDate=startDate.withDayOfMonth(1);
        LocalDate end=switch(period){case DAILY->startDate;case WEEKLY->startDate.plusDays(6);case MONTHLY->startDate.plusMonths(1).minusDays(1);};
        String key=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(concat(bytes,(period+":"+startDate).getBytes(StandardCharsets.UTF_8))));
        SalesReport report=reports.findByImportKey(key).orElseGet(SalesReport::new);
        if(report.id!=null&&report.status!=SalesReport.Status.REJECTED)throw new ResponseStatusException(HttpStatus.CONFLICT,"Este archivo ya se cargó para ese período; consulta el historial");
        List<Recipe> submitted;
        try{submitted=json.readValue(mappings,new TypeReference<List<Recipe>>(){});}catch(Exception e){throw bad("Mapeo de productos inválido");}
        if(submitted==null||submitted.size()!=items.size())throw bad("Decide cómo tratar cada ítem vendido");
        Map<String,Recipe> byName=new HashMap<>();
        for(Recipe recipe:submitted)if(recipe==null||recipe.itemName()==null||byName.putIfAbsent(recipe.itemName(),recipe)!=null)throw bad("Mapeo duplicado o inválido");
        Map<Long,Product> catalog=new HashMap<>();
        for(Product product:products.findAll())catalog.put(product.getId(),product);
        Map<Long,Line> grouped=new LinkedHashMap<>();
        List<String> errors=new ArrayList<>();
        for(MixItem item:items) {
            Recipe recipe=byName.get(item.itemName());
            if(recipe==null){errors.add("Falta asignar: "+item.itemName());continue;}
            if(recipe.ignored()){
                if(recipe.recipeId()!=null||(recipe.components()!=null&&!recipe.components().isEmpty()))errors.add("El ítem omitido tiene productos: "+item.itemName());
                continue;
            }
            if(recipe.recipeId()!=null){
                if(recipe.components()!=null&&!recipe.components().isEmpty()){errors.add("Elige receta o productos directos para "+item.itemName());continue;}
                try{addRecipeLines(recipe.recipeId(),item.sold(),catalog,grouped);}catch(Exception e){errors.add(item.itemName()+": "+message(e));}
                continue;
            }
            if(recipe.components()==null||recipe.components().isEmpty()){errors.add("Falta consumo por venta: "+item.itemName());continue;}
            Set<Long> used=new HashSet<>();
            for(Component component:recipe.components()) {
                Product product=component==null?null:catalog.get(component.productId());
                BigDecimal amount=component==null?null:component.stockUnitsPerSale();
                if(product==null||!product.isActive()||amount==null||amount.signum()<=0||amount.scale()>6||!used.add(product.getId())) {
                    errors.add("Producto o consumo inválido para "+item.itemName());continue;
                }
                BigDecimal decrease=item.sold().multiply(amount).setScale(6,java.math.RoundingMode.HALF_UP);
                if(decrease.precision()-decrease.scale()>12){errors.add("Cantidad demasiado grande para "+item.itemName());continue;}
                try {
                    int volume=capacity(product);
                    String unit="keg".equals(product.getUnit())?"L":product.getUnit();
                    BigDecimal soldMl="bottle".equalsIgnoreCase(unit)?BigDecimal.ZERO:decrease.multiply(BigDecimal.valueOf(volume));
                    BigDecimal price="keg".equals(product.getUnit())?product.getSellingPrice().divide(BigDecimal.valueOf(product.getKegSizeLitres()),java.math.MathContext.DECIMAL64):product.getSellingPrice();
                    Line previous=grouped.get(product.getId());
                    grouped.put(product.getId(),previous==null
                        ?new Line(product.getId(),product.getName(),product.getSku(),item.sold(),soldMl,decrease,unit,volume,price)
                        :new Line(product.getId(),product.getName(),product.getSku(),previous.sold().add(item.sold()),previous.soldMl().add(soldMl),previous.stockDecrease().add(decrease),unit,volume,price));
                }catch(Exception e){errors.add(message(e));}
            }
        }
        for(Line line:grouped.values())if(line.stockDecrease().compareTo(catalog.get(line.productId()).getStock())>0)errors.add("Stock insuficiente para "+line.productName());
        report.fileName=Optional.ofNullable(file.getOriginalFilename()).orElse("ProductMix.zip").replaceAll(".*[\\\\/]","");
        if(report.fileName.length()>255)report.fileName=report.fileName.substring(0,255);
        report.csvData=bytes;report.importKey=key;report.format=SalesReport.Format.PRODUCT_MIX;
        report.period=period;report.startDate=startDate;report.endDate=end;report.uploadedAt=Instant.now();report.appliedAt=null;
        report.rowCount=items.size();report.productCount=grouped.size();
        if(overlap(report))errors.add("Este período se superpone con un reporte ya aplicado");
        report.status=errors.isEmpty()?SalesReport.Status.READY:SalesReport.Status.REJECTED;
        report.linesJson=json.writeValueAsString(grouped.values());report.errorsJson=json.writeValueAsString(errors);
        if(errors.isEmpty())for(Recipe recipe:submitted){
            SalesItemRecipe entry=recipes.findByItemName(recipe.itemName()).orElseGet(SalesItemRecipe::new);
            entry.itemName=recipe.itemName();entry.recipeJson=json.writeValueAsString(recipe);recipes.save(entry);
        }
        return view(reports.save(report));
    }

    private void addRecipeLines(Long recipeId,BigDecimal sold,Map<Long,Product> catalog,Map<Long,Line> grouped){
        MenuRecipe recipe=menuRecipes.findById(recipeId).orElseThrow(()->bad("Receta inexistente"));
        for(MenuRecipeController.Ingredient ingredient:MenuRecipeController.ingredients(recipe,json)){
            Product product=catalog.get(ingredient.productId());
            if(product==null||!product.isActive())throw bad("Producto inexistente o inactivo en receta: "+recipe.name);
            BigDecimal totalMl=ingredient.amountMl().multiply(sold);
            BigDecimal decrease;
            String unit="keg".equals(product.getUnit())?"L":product.getUnit();
            if("keg".equals(product.getUnit())||"L".equalsIgnoreCase(unit))decrease=totalMl.divide(BigDecimal.valueOf(1000),6,java.math.RoundingMode.HALF_UP);
            else if("ml".equalsIgnoreCase(unit))decrease=totalMl.setScale(6,java.math.RoundingMode.HALF_UP);
            else {
                if(product.getVolumeMl()==null||product.getVolumeMl()<=0)throw bad("Configura los ml por unidad de "+product.getName());
                decrease=totalMl.divide(BigDecimal.valueOf(product.getVolumeMl()),6,java.math.RoundingMode.HALF_UP);
            }
            if(decrease.precision()-decrease.scale()>12)throw bad("Cantidad demasiado grande para "+product.getName());
            int capacity=capacity(product);
            BigDecimal price="keg".equals(product.getUnit())?product.getSellingPrice().divide(BigDecimal.valueOf(product.getKegSizeLitres()),java.math.MathContext.DECIMAL64):product.getSellingPrice();
            Line old=grouped.get(product.getId());
            grouped.put(product.getId(),old==null
                ?new Line(product.getId(),product.getName(),product.getSku(),sold,totalMl,decrease,unit,capacity,price)
                :new Line(product.getId(),product.getName(),product.getSku(),old.sold().add(sold),old.soldMl().add(totalMl),old.stockDecrease().add(decrease),unit,capacity,price));
        }
    }

    private byte[] mixBytes(MultipartFile file) throws Exception {
        if(file.isEmpty()||file.getSize()>2*1024*1024)throw bad("Selecciona un ZIP ProductMix de hasta 2 MB");
        byte[] bytes=file.getBytes();
        if(bytes.length<4||bytes[0]!='P'||bytes[1]!='K')throw bad("El archivo no es un ZIP ProductMix");
        return bytes;
    }
    private List<MixItem> productMixItems(byte[] bytes) throws Exception {
        String contents=null;int entries=0,totalBytes=0;
        try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(bytes),StandardCharsets.UTF_8)){
            ZipEntry entry;
            while((entry=zip.getNextEntry())!=null){
                if(++entries>20)throw bad("El ZIP contiene demasiados archivos");
                byte[] data=zip.readNBytes(2*1024*1024+1);
                totalBytes+=data.length;
                if(data.length>2*1024*1024||totalBytes>4*1024*1024)throw bad("El ZIP descomprimido supera el límite permitido");
                if(entry.getName().equalsIgnoreCase("All levels.csv")){
                    if(contents!=null)throw bad("El ZIP contiene varios All levels.csv");
                    contents=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString().replaceFirst("^\\uFEFF","");
                }
                zip.closeEntry();
            }
        }catch(ResponseStatusException e){throw e;}catch(Exception e){throw bad("ZIP ProductMix inválido o ilegible");}
        if(contents==null)throw bad("El ZIP debe incluir All levels.csv");
        List<List<String>> rows=parse(contents);
        if(rows.isEmpty())throw bad("All levels.csv está vacío");
        List<String> headers=rows.get(0).stream().map(this::normalize).toList();
        int type=column(headers,"type"),menu=column(headers,"menu"),item=column(headers,"item,_open_item"),qty=column(headers,"qty_sold");
        if(type<0||menu<0||item<0||qty<0)throw bad("All levels.csv necesita Type, Menu, Item, open item y Qty sold");
        Map<String,BigDecimal> totals=new LinkedHashMap<>();
        for(int i=1;i<rows.size();i++){
            List<String> row=rows.get(i);
            if(row.stream().allMatch(String::isBlank))continue;
            if(row.size()!=headers.size())throw bad("Fila "+(i+1)+": cantidad de columnas incorrecta");
            if(!"menuItem".equalsIgnoreCase(row.get(type).trim()))continue;
            String menuName=row.get(menu).trim().toUpperCase(Locale.ROOT);
            if(menuName.startsWith("FOOD")||menuName.startsWith("LUNCH"))continue;
            String name=row.get(item).trim();
            if(name.isEmpty())continue;
            if(name.length()>255)throw bad("Fila "+(i+1)+": nombre demasiado largo");
            BigDecimal sold;
            try{sold=decimal(row.get(qty));}catch(Exception e){throw bad("Fila "+(i+1)+": cantidad inválida");}
            if(sold.signum()<0||sold.scale()>3)throw bad("Fila "+(i+1)+": cantidad fuera de rango");
            if(sold.signum()>0)totals.merge(name,sold,BigDecimal::add);
        }
        if(totals.isEmpty())throw bad("All levels.csv no contiene ventas fuera de FOOD y LUNCH");
        return totals.entrySet().stream().map(e->new MixItem(e.getKey(),e.getValue(),null)).toList();
    }
    @PostMapping("/{id}/apply") @Transactional(isolation=Isolation.READ_COMMITTED) public View apply(@PathVariable Long id) {
        SalesReport r=reports.locked(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Reporte inexistente"));
        if(r.status!=SalesReport.Status.READY)throw new ResponseStatusException(HttpStatus.CONFLICT,"Solo puedes aplicar un reporte listo, una vez");
        View preview=view(r);Map<Long,BigDecimal> totals=new TreeMap<>();preview.lines().forEach(line->totals.merge(line.productId(),line.stockDecrease(),BigDecimal::add));
        // Lock all products in the same order; overlapping reports cannot apply concurrently.
        List<Product> all=products.findAll();all.sort(Comparator.comparing(Product::getId));
        for(Product p:all){em.lock(p,LockModeType.PESSIMISTIC_WRITE);em.refresh(p);}
        if(overlap(r))throw new ResponseStatusException(HttpStatus.CONFLICT,"El período se superpone con un reporte aplicado");
        for(Product p:all)if(totals.containsKey(p.getId())) {
            if(!p.isActive()||p.getStock().compareTo(totals.get(p.getId()))<0)throw bad("Stock insuficiente o producto inactivo: "+p.getName());
            String recorded=preview.lines().stream().filter(line->line.productId().equals(p.getId())).findFirst().orElseThrow().stockUnit();
            if(!recorded.equals("keg".equals(p.getUnit())?"L":p.getUnit()))throw bad("Cambió el formato de "+p.getName()+"; carga un nuevo reporte");
            Integer recordedCapacity=preview.lines().stream().filter(line->line.productId().equals(p.getId())).findFirst().orElseThrow().volumeMl();
            if(recordedCapacity!=capacity(p))throw bad("Cambió la capacidad de "+p.getName()+"; revisa el reporte");
        }
        for(Product p:all)if(totals.containsKey(p.getId())&&totals.get(p.getId()).signum()>0){
            BigDecimal decrease=totals.get(p.getId());p.setStock(p.getStock().subtract(decrease));products.save(p);
            StockMovement m=new StockMovement();m.setProduct(p);m.setMovementType(StockMovement.Type.SALE);m.setQuantityChange(decrease.negate());
            m.setReferenceType("SALES_REPORT");m.setReferenceId(r.id);m.setReason("Ventas "+r.startDate+" / "+r.endDate);movements.save(m);
        }
        r.status=SalesReport.Status.APPLIED;r.appliedAt=Instant.now();return view(reports.save(r));
    }
    private boolean overlap(SalesReport r){return reports.existsByStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(SalesReport.Status.APPLIED,r.endDate,r.startDate);}
    private int capacity(Product p){
        // Bottle sales use the CSV quantity, so volume is not needed for conversion.
        if("bottle".equalsIgnoreCase(p.getUnit()))return 1;
        if("keg".equals(p.getUnit())||"L".equalsIgnoreCase(p.getUnit()))return 1000;
        if("ml".equalsIgnoreCase(p.getUnit()))return 1;
        if(p.getVolumeMl()==null||p.getVolumeMl()<=0)throw bad("Configura los ml por "+p.getUnit()+" en Productos: "+p.getName());
        return p.getVolumeMl();
    }
    private String normalize(String value){return Normalizer.normalize(value.trim().toLowerCase(Locale.ROOT),Normalizer.Form.NFD).replaceAll("\\p{M}","").replace(' ','_');}
    private int column(List<String> headers,String... names){for(String name:names){int i=headers.indexOf(name);if(i>=0)return i;}return -1;}
    private BigDecimal decimal(String text){if(!text.trim().matches("[0-9]+([.,][0-9]+)?"))throw bad("cantidad inválida (sin separador de miles)");return new BigDecimal(text.trim().replace(',','.'));}
    private String message(Exception e){return e instanceof ResponseStatusException r?r.getReason():e instanceof CharacterCodingException?"Guarda el CSV en UTF-8":e instanceof ArithmeticException?"Usa cantidades con precisión de hasta 0,001 L/unidades":"CSV o número inválido";}
    private ResponseStatusException bad(String message){return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);}
    private byte[] concat(byte[] a,byte[] b){byte[] result=Arrays.copyOf(a,a.length+b.length);System.arraycopy(b,0,result,a.length,b.length);return result;}
    private List<List<String>> parse(String text){
        String header=text.lines().findFirst().orElse("");char delimiter=header.contains(";")?';':header.contains("\t")?'\t':',';
        List<List<String>> rows=new ArrayList<>();List<String> row=new ArrayList<>();StringBuilder cell=new StringBuilder();boolean quoted=false,closed=false;
        for(int i=0;i<text.length();i++){
            char c=text.charAt(i);
            if(quoted){if(c=='"'){if(i+1<text.length()&&text.charAt(i+1)=='"'){cell.append('"');i++;}else{quoted=false;closed=true;}}else cell.append(c);}
            else if(c==delimiter||c=='\n'||c=='\r'){row.add(cell.toString());cell.setLength(0);closed=false;if(c!=delimiter){rows.add(row);row=new ArrayList<>();if(c=='\r'&&i+1<text.length()&&text.charAt(i+1)=='\n')i++;if(rows.size()>10001)throw bad("Máximo 10.000 filas por reporte");}}
            else if(c=='"'){if(cell.length()!=0||closed)throw bad("Comillas CSV inválidas");quoted=true;}
            else {if(closed&&!Character.isWhitespace(c))throw bad("Comillas CSV inválidas");if(!closed)cell.append(c);}
        }
        if(quoted)throw bad("Comillas CSV sin cerrar");if(cell.length()>0||!row.isEmpty()){row.add(cell.toString());rows.add(row);}if(rows.size()>10001)throw bad("Máximo 10.000 filas por reporte");return rows;
    }
}
