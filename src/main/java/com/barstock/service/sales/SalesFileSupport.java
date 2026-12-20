package com.barstock.service.sales;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.text.Normalizer;
import java.util.*;

final class SalesFileSupport {
    private SalesFileSupport() {}

    static ResponseStatusException bad(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    static String utf8(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString().replaceFirst("^\\uFEFF", "");
        } catch (CharacterCodingException e) {
            throw bad("Guarda el CSV en UTF-8");
        }
    }

    static String message(ResponseStatusException error) {
        return error.getReason();
    }

    static String normalize(String value) {
        return Normalizer.normalize(value.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "").replace(' ', '_');
    }

    static int column(List<String> headers, String... names) {
        for (String name : names) {
            int index = headers.indexOf(name);
            if (index >= 0) return index;
        }
        return -1;
    }

    static BigDecimal decimal(String text) {
        if (!text.trim().matches("[0-9]+([.,][0-9]+)?")) throw bad("cantidad inválida (sin separador de miles)");
        return new BigDecimal(text.trim().replace(',', '.'));
    }

    static List<List<String>> parse(String text) {
        final int maxRowsWithHeader = 10_001;
        char delimiter = delimiter(text);
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        boolean closed = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c != '"') {
                    cell.append(c);
                } else if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else {
                    quoted = false;
                    closed = true;
                }
            } else if (c == delimiter || c == '\n' || c == '\r') {
                row.add(cell.toString());
                cell.setLength(0);
                closed = false;
                if (c != delimiter) {
                    rows.add(row);
                    row = new ArrayList<>();
                    if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                    if (rows.size() > maxRowsWithHeader) throw bad("Máximo 10.000 filas por reporte");
                }
            } else if (c == '"') {
                if (!cell.isEmpty() || closed) throw bad("Comillas CSV inválidas");
                quoted = true;
            } else {
                if (closed && !Character.isWhitespace(c)) throw bad("Comillas CSV inválidas");
                if (!closed) cell.append(c);
            }
        }
        if (quoted) throw bad("Comillas CSV sin cerrar");
        if (!cell.isEmpty() || !row.isEmpty() || closed) {
            row.add(cell.toString());
            rows.add(row);
        }
        if (rows.size() > maxRowsWithHeader) throw bad("Máximo 10.000 filas por reporte");
        return rows;
    }

    private static char delimiter(String text) {
        boolean quoted = false;
        boolean tab = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') quoted = !quoted;
            if (quoted) continue;
            if (c == '\n' || c == '\r') break;
            if (c == ';') return ';';
            if (c == '\t') tab = true;
        }
        return tab ? '\t' : ',';
    }
}
