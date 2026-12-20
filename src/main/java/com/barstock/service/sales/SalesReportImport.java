package com.barstock.service.sales;

import com.barstock.model.*;
import com.barstock.repository.*;
import com.barstock.service.BusinessCalendar;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.*;

import static com.barstock.service.sales.SalesFileSupport.*;

@Service
public class SalesReportImport {
    private final SalesReportRepository reports;
    private final ProductRepository products;
    private final SalesItemRecipeRepository mappings;
    private final MenuRecipeRepository recipes;
    private final SalesRecipeLinkRepository links;
    private final MenuIngredients ingredients;
    private final ReportView.Codec codec;
    private final ObjectMapper json;
    private final BusinessCalendar calendar;
    private final DirectCsvReader csv = new DirectCsvReader();
    private final ProductMixReader mix = new ProductMixReader();

    public SalesReportImport(SalesReportRepository reports, ProductRepository products, SalesItemRecipeRepository mappings,
                             MenuRecipeRepository recipes, SalesRecipeLinkRepository links, MenuIngredients ingredients,
                             ReportView.Codec codec, ObjectMapper json, BusinessCalendar calendar) {
        this.reports = reports;
        this.products = products;
        this.mappings = mappings;
        this.recipes = recipes;
        this.links = links;
        this.ingredients = ingredients;
        this.codec = codec;
        this.json = json;
        this.calendar = calendar;
    }

    public record CsvChoice(String sku, Long recipeId) {}
    public record CsvItem(String sku, String name, BigDecimal sold, Long recipeId, boolean matchesProduct) {}
    public record CsvPreview(List<CsvItem> items) {}
    public record Component(Long productId, BigDecimal stockUnitsPerSale) {}
    public record Recipe(String itemName, boolean ignored, List<Component> components, Long recipeId) {}
    public record MixItem(String itemName, BigDecimal sold, Recipe recipe) {}
    public record MixPreview(List<MixItem> items) {}

    @Transactional(readOnly = true)
    public CsvPreview previewCsv(byte[] bytes) {
        DirectCsvReader.Result read = csv.read(bytes);
        if (!read.errors().isEmpty()) throw bad(read.errors().get(0));
        Catalog catalog = new Catalog(products.findAll());
        Map<String, Long> saved = csvLinks();
        Map<String, CsvItem> found = new LinkedHashMap<>();
        for (DirectCsvReader.Item item : read.items()) {
            CsvItem old = found.get(item.sku());
            found.put(item.sku(), new CsvItem(item.sku(), item.name(), old == null ? item.sold() : old.sold().add(item.sold()),
                saved.get(item.sku()), catalog.codes.containsKey(item.sku())));
        }
        return new CsvPreview(List.copyOf(found.values()));
    }

    @Transactional(readOnly = true)
    public MixPreview previewMix(byte[] bytes) {
        List<ProductMixReader.Item> items = mix.read(bytes);
        Map<String, Recipe> saved = new HashMap<>();
        for (SalesItemRecipe entry : mappings.findAll()) {
            try {
                saved.put(entry.itemName, json.readValue(entry.recipeJson, Recipe.class));
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new IllegalStateException("Mapeo guardado inválido", e);
            }
        }
        return new MixPreview(items.stream().map(item -> new MixItem(item.itemName(), item.sold(), saved.get(item.itemName()))).toList());
    }

    @Transactional
    public ReportView uploadCsv(byte[] bytes, String name, SalesReport.Period period, LocalDate startDate, String recipeLinks) {
        SalesReport report = prepare(bytes, name, period, startDate, SalesReport.Format.CSV);
        List<CsvChoice> choices = null;
        Map<String, Long> selected = csvLinks();
        if (recipeLinks != null) {
            choices = readInput(recipeLinks, new TypeReference<>() {}, "Vínculos de recetas inválidos");
            selected.clear();
            for (CsvChoice choice : choices) {
                if (choice == null || choice.sku() == null || choice.sku().isBlank() || choice.sku().length() > 255 || selected.containsKey(choice.sku()))
                    throw bad("Vínculos de recetas duplicados o inválidos");
                selected.put(choice.sku(), choice.recipeId());
            }
        }

        List<String> errors = new ArrayList<>();
        List<StockConsumption.Line> lines = List.of();
        try {
            DirectCsvReader.Result read = csv.read(bytes);
            report.rowCount = read.rowCount();
            errors.addAll(read.errors());
            Catalog catalog = new Catalog(products.findAll());
            List<StockConsumption.Consumption> direct = new ArrayList<>();
            List<StockConsumption.Consumption> recipe = new ArrayList<>();
            Map<Long, MenuRecipe> visited = new HashMap<>();
            for (DirectCsvReader.Item item : read.items()) {
                try {
                    Long recipeId = selected.get(item.sku());
                    if (recipeId == null) direct.add(StockConsumption.direct(catalog.direct(item.sku()), item));
                    else recipe.addAll(fromRecipe(recipeId, item.sold(), catalog, visited));
                } catch (ResponseStatusException e) {
                    if (errors.size() < 100) errors.add("Fila " + item.row() + ": " + message(e));
                }
            }
            if (choices != null && !read.seenSkus().equals(selected.keySet()))
                errors.add("Confirma un vínculo o producto directo para cada SKU del CSV");
            if (!recipe.isEmpty()) report.format = SalesReport.Format.CSV_RECIPE;
            direct.addAll(recipe);
            lines = normalize(direct, catalog, errors);
        } catch (ResponseStatusException e) {
            errors.add(message(e));
        }
        ReportView result = persist(report, lines, errors);
        if (result.status() == SalesReport.Status.READY && choices != null) {
            for (CsvChoice choice : choices) {
                Optional<SalesRecipeLink> old = links.findBySku(choice.sku());
                if (choice.recipeId() == null) old.ifPresent(links::delete);
                else {
                    SalesRecipeLink link = old.orElseGet(SalesRecipeLink::new);
                    link.sku = choice.sku();
                    link.recipeId = choice.recipeId();
                    links.save(link);
                }
            }
        }
        return result;
    }

    @Transactional
    public ReportView uploadMix(byte[] bytes, String name, SalesReport.Period period, LocalDate startDate, String input) {
        List<ProductMixReader.Item> items = mix.read(bytes);
        SalesReport report = prepare(bytes, name, period, startDate, SalesReport.Format.PRODUCT_MIX);
        report.rowCount = items.size();
        List<Recipe> submitted = readInput(input, new TypeReference<>() {}, "Mapeo de productos inválido");
        if (submitted.size() != items.size()) throw bad("Decide cómo tratar cada ítem vendido");
        Map<String, Recipe> byName = new HashMap<>();
        for (Recipe recipe : submitted) {
            if (recipe == null || recipe.itemName() == null || byName.putIfAbsent(recipe.itemName(), recipe) != null)
                throw bad("Mapeo duplicado o inválido");
        }

        Catalog catalog = new Catalog(products.findAll());
        Map<Long, MenuRecipe> visited = new HashMap<>();
        List<StockConsumption.Consumption> consumption = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (ProductMixReader.Item item : items) {
            try {
                Recipe recipe = byName.get(item.itemName());
                if (recipe == null) throw bad("Falta asignar");
                boolean hasComponents = recipe.components() != null && !recipe.components().isEmpty();
                if (recipe.ignored()) {
                    if (recipe.recipeId() != null || hasComponents) throw bad("El ítem omitido tiene productos");
                } else if (recipe.recipeId() != null) {
                    if (hasComponents) throw bad("Elige receta o productos directos");
                    consumption.addAll(fromRecipe(recipe.recipeId(), item.sold(), catalog, visited));
                } else {
                    if (!hasComponents) throw bad("Falta consumo por venta");
                    Set<Long> used = new HashSet<>();
                    List<StockConsumption.Consumption> itemLines = new ArrayList<>();
                    for (Component component : recipe.components()) {
                        Product product = component == null ? null : catalog.products.get(component.productId());
                        BigDecimal amount = component == null ? null : component.stockUnitsPerSale();
                        if (product == null || !product.isActive() || amount == null || amount.signum() <= 0 ||
                            amount.scale() > 6 || amount.precision() - amount.scale() > 12 || !used.add(product.getId()))
                            throw bad("Producto o consumo inválido");
                        itemLines.add(StockConsumption.mapped(product, item.sold(), amount));
                    }
                    consumption.addAll(itemLines);
                }
            } catch (ResponseStatusException e) {
                errors.add(item.itemName() + ": " + message(e));
            }
        }

        ReportView result = persist(report, normalize(consumption, catalog, errors), errors);
        if (result.status() == SalesReport.Status.READY) {
            for (Recipe recipe : submitted) {
                SalesItemRecipe entry = mappings.findByItemName(recipe.itemName()).orElseGet(SalesItemRecipe::new);
                entry.itemName = recipe.itemName();
                entry.recipeJson = write(recipe);
                mappings.save(entry);
            }
        }
        return result;
    }

    private List<StockConsumption.Consumption> fromRecipe(Long id, BigDecimal sold, Catalog catalog, Map<Long, MenuRecipe> fetched) {
        MenuRecipe recipe = fetched.computeIfAbsent(id, key -> recipes.findById(key).orElseThrow(() -> bad("Receta inexistente")));
        List<StockConsumption.Consumption> result = new ArrayList<>();
        for (MenuIngredients.Ingredient ingredient : ingredients.read(recipe)) {
            if (ingredient == null || ingredient.productId() == null || ingredient.amountMl() == null || ingredient.amountMl().signum() <= 0)
                throw bad("Ingrediente guardado inválido en " + recipe.name);
            Product product = catalog.products.get(ingredient.productId());
            if (product == null || !product.isActive()) throw bad("Producto inexistente o inactivo en receta: " + recipe.name);
            result.add(StockConsumption.ingredient(product, sold, ingredient.amountMl()));
        }
        return result;
    }

    private List<StockConsumption.Line> normalize(List<StockConsumption.Consumption> inputs, Catalog catalog, List<String> errors) {
        Map<Long, StockConsumption.Total> grouped = new LinkedHashMap<>();
        for (StockConsumption.Consumption input : inputs)
            grouped.computeIfAbsent(input.product().getId(), ignored -> new StockConsumption.Total(input.product())).add(input);
        List<StockConsumption.Line> lines = new ArrayList<>();
        for (StockConsumption.Total total : grouped.values()) {
            try {
                StockConsumption.Line line = total.line();
                if (line == null) continue;
                if (line.stockDecrease().compareTo(catalog.products.get(line.productId()).getStock()) > 0)
                    errors.add("Stock insuficiente para " + line.productName());
                lines.add(line);
            } catch (ResponseStatusException e) {
                errors.add(message(e));
            }
        }
        return lines;
    }

    private SalesReport prepare(byte[] bytes, String name, SalesReport.Period period, LocalDate start, SalesReport.Format format) {
        LocalDate first = period == SalesReport.Period.MONTHLY ? start.withDayOfMonth(1) : start;
        LocalDate end = switch (period) {
            case DAILY -> first;
            case WEEKLY -> first.plusDays(6);
            case MONTHLY -> first.plusMonths(1).minusDays(1);
        };
        String key = importKey(bytes, period + ":" + first);
        SalesReport report = reports.findByImportKey(key).orElseGet(SalesReport::new);
        if (report.id != null && report.status != SalesReport.Status.REJECTED)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Este archivo ya se cargó para ese período; consulta el historial");

        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        String fileName = name.substring(slash + 1);
        report.fileName = fileName.substring(0, Math.min(255, fileName.length()));
        report.csvData = bytes;
        report.importKey = key;
        report.format = format;
        report.period = period;
        report.startDate = first;
        report.endDate = end;
        report.uploadedAt = calendar.now();
        report.appliedAt = null;
        report.rowCount = 0;
        return report;
    }

    private ReportView persist(SalesReport report, List<StockConsumption.Line> lines, List<String> errors) {
        if (reports.existsByStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(SalesReport.Status.APPLIED, report.endDate, report.startDate))
            errors.add("Este período se superpone con un reporte ya aplicado");
        report.status = errors.isEmpty() ? SalesReport.Status.READY : SalesReport.Status.REJECTED;
        report.productCount = lines.size();
        codec.saveLines(report, lines);
        report.errorsJson = write(errors);
        return codec.view(reports.save(report));
    }

    private Map<String, Long> csvLinks() {
        Map<String, Long> saved = new HashMap<>();
        for (SalesRecipeLink link : links.findAll()) saved.put(link.sku, link.recipeId);
        return saved;
    }

    private <T> T readInput(String input, TypeReference<T> type, String reason) {
        try {
            T value = json.readValue(input, type);
            if (value == null) throw bad(reason);
            return value;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw bad(reason);
        }
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("No se pudo guardar el reporte de ventas", e);
        }
    }

    private static String importKey(byte[] bytes, String scope) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(bytes);
            return HexFormat.of().formatHex(digest.digest(scope.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }

    private static final class Catalog {
        private final Map<Long, Product> products = new HashMap<>();
        private final Map<String, Set<Product>> codes = new HashMap<>();

        Catalog(List<Product> entries) {
            for (Product product : entries) {
                products.put(product.getId(), product);
                codes.computeIfAbsent(product.getSku(), ignored -> new HashSet<>()).add(product);
                for (ProductSupplierSku sku : product.getSupplierSkus())
                    codes.computeIfAbsent(sku.getSku(), ignored -> new HashSet<>()).add(product);
            }
        }

        Product direct(String sku) {
            Set<Product> matches = codes.getOrDefault(sku, Set.of());
            if (matches.size() != 1)
                throw bad(matches.isEmpty() ? "SKU desconocido: " + sku : "SKU ambiguo: " + sku + ". Usa el SKU interno");
            Product product = matches.iterator().next();
            if (!product.isActive()) throw bad("producto inactivo: " + sku);
            return product;
        }
    }
}
