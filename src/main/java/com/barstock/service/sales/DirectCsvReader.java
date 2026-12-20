package com.barstock.service.sales;

import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.*;

import static com.barstock.service.sales.SalesFileSupport.*;

final class DirectCsvReader {
    record Item(int row, String sku, String name, BigDecimal sold, BigDecimal soldMl) {}
    record Result(List<Item> items, Set<String> seenSkus, int rowCount, List<String> errors) {}

    Result read(byte[] bytes) {
        List<List<String>> rows = parse(utf8(bytes));
        if (rows.isEmpty()) throw bad("El CSV está vacío");
        List<String> headers = rows.get(0).stream().map(SalesFileSupport::normalize).toList();
        if (new HashSet<>(headers).size() != headers.size()) throw bad("El CSV tiene encabezados repetidos");
        int sku = column(headers, "sku", "codigo", "productsku", "supplier_sku");
        int qty = column(headers, "cantidad_vendida", "quantity", "cantidad", "qty", "sold");
        int ml = column(headers, "mililitros_vendidos", "millilitres_sold", "milliliters_sold", "ml_sold", "ml_vendidos", "mililitros", "ml");
        int name = column(headers, "nombre_del_item", "nombre", "item_name", "name");
        if (sku < 0 || qty < 0 || ml < 0) throw bad("El CSV necesita SKU, cantidad vendida y mililitros vendidos");

        List<Item> items = new ArrayList<>();
        Set<String> seenSkus = new HashSet<>();
        List<String> errors = new ArrayList<>();
        int count = 0;
        for (int i = 1; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            if (row.stream().allMatch(String::isBlank)) continue;
            count++;
            try {
                if (row.size() != headers.size()) throw bad("cantidad de columnas incorrecta");
                String code = row.get(sku).trim();
                if (code.isEmpty()) throw bad("SKU vacío");
                seenSkus.add(code);
                BigDecimal sold = decimal(row.get(qty));
                if (sold.scale() > 6 || sold.precision() - sold.scale() > 12)
                    throw bad("cantidad vendida fuera de rango");
                // Recipe-mapped items use quantity alone, so the caller validates ml only for direct sales.
                BigDecimal soldMl = null;
                try {
                    soldMl = decimal(row.get(ml));
                    if (soldMl.scale() > 3 || soldMl.precision() - soldMl.scale() > 12) soldMl = null;
                } catch (ResponseStatusException ignored) {
                    // Not an error if this SKU is mapped to a recipe.
                }
                items.add(new Item(i + 1, code, name < 0 ? "" : row.get(name).trim(), sold, soldMl));
            } catch (ResponseStatusException e) {
                if (errors.size() < 100) errors.add("Fila " + (i + 1) + ": " + message(e));
            }
        }
        if (count == 0) errors.add("El CSV no contiene ventas");
        return new Result(items, seenSkus, count, errors);
    }
}
