package com.barstock.service.sales;

import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static com.barstock.service.sales.SalesFileSupport.*;

final class ProductMixReader {
    private static final int MAX_ENTRY_BYTES = 2 * 1024 * 1024;
    private static final int MAX_TOTAL_BYTES = 4 * 1024 * 1024;
    private static final int MAX_ENTRIES = 20;
    record Item(String itemName, BigDecimal sold) {}

    List<Item> read(byte[] bytes) {
        List<List<String>> rows = parse(readDataFile(bytes));
        if (rows.isEmpty()) throw bad("All levels.csv está vacío");
        List<String> headers = rows.get(0).stream().map(SalesFileSupport::normalize).toList();
        if (new HashSet<>(headers).size() != headers.size()) throw bad("All levels.csv tiene encabezados repetidos");
        int type = column(headers, "type");
        int menu = column(headers, "menu");
        int item = column(headers, "item,_open_item");
        int qty = column(headers, "qty_sold");
        if (type < 0 || menu < 0 || item < 0 || qty < 0)
            throw bad("All levels.csv necesita Type, Menu, Item, open item y Qty sold");

        Map<String, BigDecimal> totals = new LinkedHashMap<>();
        for (int i = 1; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            if (row.stream().allMatch(String::isBlank)) continue;
            if (row.size() != headers.size()) throw bad("Fila " + (i + 1) + ": cantidad de columnas incorrecta");
            if (!"menuItem".equalsIgnoreCase(row.get(type).trim())) continue;
            String menuName = row.get(menu).trim().toUpperCase(Locale.ROOT);
            if (menuName.startsWith("FOOD") || menuName.startsWith("LUNCH")) continue;
            String name = row.get(item).trim();
            if (name.isEmpty()) continue;
            if (name.length() > 255) throw bad("Fila " + (i + 1) + ": nombre demasiado largo");

            BigDecimal sold;
            try {
                sold = decimal(row.get(qty));
            } catch (ResponseStatusException e) {
                throw bad("Fila " + (i + 1) + ": cantidad inválida");
            }
            if (sold.scale() > 3 || sold.precision() - sold.scale() > 12)
                throw bad("Fila " + (i + 1) + ": cantidad fuera de rango");
            if (sold.signum() > 0) totals.merge(name, sold, BigDecimal::add);
        }
        if (totals.isEmpty()) throw bad("All levels.csv no contiene ventas fuera de FOOD y LUNCH");
        return totals.entrySet().stream().map(entry -> new Item(entry.getKey(), entry.getValue())).toList();
    }

    private String readDataFile(byte[] bytes) {
        if (bytes.length < 4 || bytes[0] != 'P' || bytes[1] != 'K')
            throw bad("El archivo no es un ZIP ProductMix");
        String contents = null;
        int entries = 0;
        int totalBytes = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES) throw bad("El ZIP contiene demasiados archivos");
                byte[] data = zip.readNBytes(MAX_ENTRY_BYTES + 1);
                totalBytes += data.length;
                if (data.length > MAX_ENTRY_BYTES || totalBytes > MAX_TOTAL_BYTES)
                    throw bad("El ZIP descomprimido supera el límite permitido");
                if (entry.getName().equalsIgnoreCase("All levels.csv")) {
                    if (contents != null) throw bad("El ZIP contiene varios All levels.csv");
                    contents = utf8(data);
                }
                zip.closeEntry();
            }
        } catch (ResponseStatusException e) {
            throw e;
        } catch (java.io.IOException e) {
            throw bad("ZIP ProductMix inválido o ilegible");
        }
        if (contents == null) throw bad("El ZIP debe incluir All levels.csv");
        return contents;
    }
}
