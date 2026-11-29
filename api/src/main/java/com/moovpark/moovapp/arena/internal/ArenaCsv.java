package com.moovpark.moovapp.arena.internal;

import java.util.ArrayList;
import java.util.List;

/**
 * Đọc CSV bộ câu hỏi Đấu trường (A10): mỗi dòng {@code câu hỏi, A, B, C, D, đáp án đúng} (đáp án là A đến D hoặc 1 đến 4). Hàm thuần, không đụng DB.
 *
 * <p>Theo RFC 4180: trường có dấu phẩy, dấu ngoặc kép hay xuống dòng thì bọc trong ngoặc kép, ngoặc kép bên trong gấp đôi. Dấu phân cách là dấu phẩy
 * (Excel tiếng Việt hay xuất dấu chấm phẩy: nhận cả hai, chọn theo dòng đầu). Dòng đầu là tiêu đề (ô đầu là "prompt" hay "câu hỏi") thì bỏ.</p>
 */
final class ArenaCsv {

    /** Một dòng dữ liệu đã tách: số dòng (từ 1, tính cả dòng tiêu đề) và các ô. */
    record Row(int line, List<String> cells) {
    }

    private ArenaCsv() {
    }

    static List<Row> parse(String text) {
        String normalized = text.startsWith("﻿") ? text.substring(1) : text;
        char separator = separator(normalized);
        List<Row> rows = new ArrayList<>();
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        boolean any = false;
        int line = 1;
        int rowLine = 1;
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < normalized.length() && normalized.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    if (c == '\n') {
                        line++;
                    }
                    cell.append(c);
                }
            } else if (c == '"' && cell.isEmpty()) {
                quoted = true;
                any = true;
            } else if (c == separator) {
                cells.add(cell.toString());
                cell.setLength(0);
                any = true;
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < normalized.length() && normalized.charAt(i + 1) == '\n') {
                    i++;
                }
                if (any || !cell.isEmpty()) {
                    cells.add(cell.toString());
                    rows.add(new Row(rowLine, List.copyOf(cells)));
                }
                cells = new ArrayList<>();
                cell.setLength(0);
                any = false;
                line++;
                rowLine = line;
            } else {
                cell.append(c);
                any = true;
            }
        }
        if (any || !cell.isEmpty()) {
            cells.add(cell.toString());
            rows.add(new Row(rowLine, List.copyOf(cells)));
        }
        if (!rows.isEmpty()) {
            String first = rows.get(0).cells().get(0).trim().toLowerCase(java.util.Locale.ROOT);
            if (first.equals("prompt") || first.equals("câu hỏi") || first.equals("cau hoi")) {
                rows.remove(0);
            }
        }
        return rows;
    }

    /** Dấu chấm phẩy nếu dòng đầu (ngoài ngoặc kép) có nhiều dấu chấm phẩy hơn dấu phẩy. */
    private static char separator(String text) {
        int commas = 0;
        int semicolons = 0;
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                quoted = !quoted;
            } else if (!quoted) {
                if (c == '\n' || c == '\r') {
                    break;
                }
                if (c == ',') {
                    commas++;
                } else if (c == ';') {
                    semicolons++;
                }
            }
        }
        return semicolons > commas ? ';' : ',';
    }
}
