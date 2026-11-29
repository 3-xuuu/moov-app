package com.moovpark.moovapp.content.internal.activity;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Kiểm tra cấu trúc của lưới và chương trình của bài {@code CODE_GRID} (B24). Dùng cho CẢ HAI chỗ nhận dữ liệu từ ngoài: lời giải mẫu của giáo viên
 * ({@link ActivityCodec}) và chương trình học sinh nộp ({@link ActivityScorer}); cùng luật nên không có chương trình nào lọt vào {@link GridRunner} mà chưa
 * qua đây. Ném {@link Invalid} với câu nói rõ chỗ sai; người gọi đổi thành lỗi của mình (ACTIVITY_INVALID hay ANSWER_INVALID).
 */
final class GridPrograms {

    static final int MAX_WIDTH = 10;
    static final int MAX_HEIGHT = 8;
    static final int MAX_BLOCKS = 50;
    static final int MAX_REPEAT = 20;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,24}");
    private static final String CELLS = ".=~BTo*^>v<";

    private GridPrograms() {
    }

    static final class Invalid extends RuntimeException {
        Invalid(String message) {
            super(message, null, false, false);
        }
    }

    /** Lưới: 1 đến 8 hàng, 1 đến 10 cột, hàng đều nhau, chỉ ký tự hợp lệ, đúng một ô xuất phát và đúng một đích. */
    static void checkRows(List<String> rows) {
        if (rows == null || rows.isEmpty() || rows.size() > MAX_HEIGHT) {
            throw new Invalid("lưới phải có từ 1 đến " + MAX_HEIGHT + " hàng");
        }
        int width = rows.get(0).length();
        if (width < 1 || width > MAX_WIDTH) {
            throw new Invalid("lưới phải có từ 1 đến " + MAX_WIDTH + " cột");
        }
        int starts = 0;
        int goals = 0;
        for (String row : rows) {
            if (row.length() != width) {
                throw new Invalid("mọi hàng của lưới phải dài bằng nhau");
            }
            for (int i = 0; i < row.length(); i++) {
                char c = row.charAt(i);
                if (CELLS.indexOf(c) < 0) {
                    throw new Invalid("ô '" + c + "' không hợp lệ");
                }
                if ("^>v<".indexOf(c) >= 0) {
                    starts++;
                } else if (c == '*') {
                    goals++;
                }
            }
        }
        if (starts != 1) {
            throw new Invalid("lưới phải có đúng một ô xuất phát");
        }
        if (goals != 1) {
            throw new Invalid("lưới phải có đúng một đích");
        }
    }

    /**
     * Chương trình: chỉ dùng khối cho phép, id hợp lệ và không trùng, REPEAT có {@code times} từ 1 đến {@value #MAX_REPEAT} và có {@code body} không rỗng,
     * IF_OBSTACLE có {@code then} không rỗng, các khối khác không có phần con, lồng không quá {@link GridRunner#MAX_DEPTH}, tổng số khối không quá {@code maxBlocks}.
     */
    static void checkProgram(List<GridRunner.Node> program, Set<String> allowed, int maxBlocks) {
        if (program == null || program.isEmpty()) {
            throw new Invalid("chương trình không có khối nào");
        }
        Set<String> ids = new HashSet<>();
        checkNodes(program, allowed, ids, 0);
        if (ids.size() > Math.min(maxBlocks, MAX_BLOCKS)) {
            throw new Invalid("chương trình dùng " + ids.size() + " khối, nhiều hơn mức tối đa " + Math.min(maxBlocks, MAX_BLOCKS));
        }
    }

    private static void checkNodes(List<GridRunner.Node> nodes, Set<String> allowed, Set<String> ids, int depth) {
        if (depth > GridRunner.MAX_DEPTH) {
            throw new Invalid("các khối lồng nhau quá sâu");
        }
        for (GridRunner.Node node : nodes) {
            if (node == null || node.type() == null || !GridRunner.ALL_BLOCKS.contains(node.type())) {
                throw new Invalid("có khối không hợp lệ");
            }
            if (!allowed.contains(node.type())) {
                throw new Invalid("khối " + node.type() + " không được dùng trong bài này");
            }
            if (node.id() == null || !ID.matcher(node.id()).matches() || !ids.add(node.id())) {
                throw new Invalid("id khối thiếu, sai định dạng hoặc bị trùng");
            }
            if (ids.size() > MAX_BLOCKS) {
                throw new Invalid("chương trình có quá nhiều khối");
            }
            boolean repeat = GridRunner.REPEAT.equals(node.type());
            boolean branch = GridRunner.IF_OBSTACLE.equals(node.type());
            if (repeat) {
                if (node.times() == null || node.times() < 1 || node.times() > MAX_REPEAT) {
                    throw new Invalid("khối lặp phải lặp từ 1 đến " + MAX_REPEAT + " lần");
                }
                if (node.body() == null || node.body().isEmpty()) {
                    throw new Invalid("khối lặp phải có khối bên trong");
                }
            } else if (node.times() != null || node.body() != null) {
                throw new Invalid("khối " + node.type() + " không có phần lặp");
            }
            if (branch) {
                if (node.then() == null || node.then().isEmpty()) {
                    throw new Invalid("khối \"nếu\" phải có khối bên trong");
                }
            } else if (node.then() != null || node.otherwise() != null) {
                throw new Invalid("khối " + node.type() + " không có nhánh \"nếu\"");
            }
            if (repeat) {
                checkNodes(node.body(), allowed, ids, depth + 1);
            }
            if (branch) {
                checkNodes(node.then(), allowed, ids, depth + 1);
                if (node.otherwise() != null) {
                    checkNodes(node.otherwise(), allowed, ids, depth + 1);
                }
            }
        }
    }
}
