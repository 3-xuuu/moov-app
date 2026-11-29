package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Bộ chạy bài lập trình Robot trên lưới ({@code CODE_GRID}, B24). Chạy TẤT ĐỊNH, thuần, không đụng DB hay mạng: server chấm bằng bộ này, KHÔNG tin kết
 * quả client gửi. Bộ chạy TypeScript ({@code web/src/features/activities/code-grid/gridRunner.ts}) chỉ để vẽ hoạt hình và PHẢI cho cùng kết quả: hai bên dùng
 * chung các ca mẫu ở {@code api/src/test/resources/grid-cases/cases.json} (JUnit ở đây, Playwright ở web). Đổi luật ở đây thì đổi cả bên kia và thêm ca mẫu.
 *
 * <h4>Lưới</h4>
 * Mỗi hàng là một chuỗi, ký tự: {@code .} cỏ, {@code =} kim loại, {@code ~} vũng nước, {@code B} thùng, {@code T} cây, {@code o} xu (trên cỏ), {@code *} đích,
 * và ô xuất phát kèm hướng {@code ^ > v <} (bắc, đông, nam, tây; trên cỏ). Toạ độ x theo cột từ 0, y theo hàng từ 0 ở trên cùng; bắc là y giảm.
 *
 * <h4>Khối lệnh</h4>
 * {@code FORWARD} đi một ô; {@code TURN_LEFT}, {@code TURN_RIGHT} quay tại chỗ; {@code JUMP} nhảy qua ô trước mặt tới ô thứ hai (ô giữa là thùng hay vũng
 * nước thì qua được, ô cây thì không); {@code WAIT} không làm gì; {@code PICK} nhặt xu ở ô đang đứng; {@code REPEAT} lặp {@code times} lần phần {@code body};
 * {@code IF_OBSTACLE} nếu phía trước có vật cản (ngoài lưới, thùng, cây hay vũng nước: mọi thứ khiến {@code FORWARD} lỗi) thì chạy {@code then}, không thì {@code else}.
 *
 * <h4>Kết quả</h4>
 * Mỗi khối chạy (kể cả khối chứa) tính một bước; quá {@link #STEP_LIMIT} là lỗi {@code STEP_LIMIT}. Lỗi đầu tiên dừng chương trình và ghi {@code {step, blockId, x, y,
 * reason}} với {@code x, y} là ô robot đang đứng LÚC lỗi (trước khi di chuyển hỏng). Hết chương trình mà robot chưa ở đích là lỗi {@code GOAL_NOT_REACHED}.
 * Sao: 0 chưa về đích, 1 chỉ về đích, 2 về đích và nhặt đủ xu, 3 như 2 và không vượt {@code starBlocks} khối.
 */
public final class GridRunner {

    public static final int STEP_LIMIT = 1_000;
    /** Độ sâu lồng tối đa của chương trình (REPEAT trong REPEAT...): chặn đệ quy sâu từ dữ liệu ngoài. */
    public static final int MAX_DEPTH = 6;

    public static final String FORWARD = "FORWARD";
    public static final String TURN_LEFT = "TURN_LEFT";
    public static final String TURN_RIGHT = "TURN_RIGHT";
    public static final String JUMP = "JUMP";
    public static final String WAIT = "WAIT";
    public static final String PICK = "PICK";
    public static final String REPEAT = "REPEAT";
    public static final String IF_OBSTACLE = "IF_OBSTACLE";
    public static final List<String> ALL_BLOCKS = List.of(FORWARD, TURN_LEFT, TURN_RIGHT, JUMP, WAIT, PICK, REPEAT, IF_OBSTACLE);

    /**
     * Một khối của chương trình (cây JSON). {@code times} chỉ cho REPEAT; {@code body} cho REPEAT; {@code then} và {@code otherwise} (JSON {@code else}) cho
     * IF_OBSTACLE. Id do trình soạn đặt, duy nhất trong chương trình, để tô đỏ đúng khối gây lỗi.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Node(String id, String type, Integer times, List<Node> body, List<Node> then, @JsonProperty("else") List<Node> otherwise) {
    }

    /** @param step bước thứ mấy (từ 1); @param reason HIT_CRATE, HIT_TREE, WATER, OUT_OF_GRID, GOAL_NOT_REACHED hoặc STEP_LIMIT */
    public record Failure(int step, String blockId, int x, int y, String reason) {
    }

    /** @param error null khi chạy xong không lỗi; @param blocks số khối của chương trình (mọi khối, kể cả lồng); @param steps số bước đã chạy */
    public record Result(boolean reached, int coins, int coinsTotal, int blocks, int steps, int stars, Failure error) {
    }

    private static final int[] DX = {0, 1, 0, -1};
    private static final int[] DY = {-1, 0, 1, 0};

    private final char[][] cells;
    private final int width;
    private final int height;
    private int x;
    private int y;
    private int dir;
    private int coins;
    private int steps;
    private String lastBlock;

    private GridRunner(List<String> rows) {
        this.height = rows.size();
        this.width = rows.get(0).length();
        this.cells = new char[height][];
        for (int r = 0; r < height; r++) {
            cells[r] = rows.get(r).toCharArray();
            for (int c = 0; c < width; c++) {
                int facing = "^>v<".indexOf(cells[r][c]);
                if (facing >= 0) {
                    x = c;
                    y = r;
                    dir = facing;
                    cells[r][c] = '.';
                }
            }
        }
    }

    /** Số xu trên lưới. */
    public static int coinsIn(List<String> rows) {
        int total = 0;
        for (String row : rows) {
            for (int i = 0; i < row.length(); i++) {
                if (row.charAt(i) == 'o') {
                    total++;
                }
            }
        }
        return total;
    }

    /** Số khối của chương trình, kể cả khối lồng. */
    public static int countBlocks(List<Node> program) {
        int total = 0;
        for (Node node : program) {
            total += 1 + countBlocks(node.body() == null ? List.of() : node.body()) + countBlocks(node.then() == null ? List.of() : node.then())
                    + countBlocks(node.otherwise() == null ? List.of() : node.otherwise());
        }
        return total;
    }

    /** Chạy một chương trình trên lưới. {@code rows} đã qua {@link ActivityCodec} (đủ một ô xuất phát, một đích, hàng đều nhau). */
    public static Result run(List<String> rows, int starBlocks, List<Node> program) {
        GridRunner runner = new GridRunner(rows);
        int total = coinsIn(rows);
        int blocks = countBlocks(program);
        Failure failure = null;
        try {
            runner.exec(program, 0);
            if (runner.cells[runner.y][runner.x] != '*') {
                failure = new Failure(runner.steps, runner.lastBlock, runner.x, runner.y, "GOAL_NOT_REACHED");
            }
        } catch (RunError e) {
            failure = e.failure;
        }
        boolean reached = failure == null;
        int stars = !reached ? 0 : runner.coins < total ? 1 : blocks <= starBlocks ? 3 : 2;
        return new Result(reached, runner.coins, total, blocks, runner.steps, stars, failure);
    }

    private static final class RunError extends RuntimeException {
        final transient Failure failure;

        RunError(Failure failure) {
            super(failure.reason(), null, false, false);
            this.failure = failure;
        }
    }

    private void exec(List<Node> nodes, int depth) {
        if (nodes == null) {
            return;
        }
        if (depth > MAX_DEPTH) {
            throw error("STEP_LIMIT", null);
        }
        for (Node node : nodes) {
            if (++steps > STEP_LIMIT) {
                throw error("STEP_LIMIT", node.id());
            }
            lastBlock = node.id();
            switch (node.type()) {
                case FORWARD -> move(node, 1);
                case JUMP -> move(node, 2);
                case TURN_LEFT -> dir = (dir + 3) % 4;
                case TURN_RIGHT -> dir = (dir + 1) % 4;
                case WAIT -> {
                }
                case PICK -> {
                    if (cells[y][x] == 'o') {
                        cells[y][x] = '.';
                        coins++;
                    }
                }
                case REPEAT -> {
                    int times = node.times() == null ? 0 : node.times();
                    for (int i = 0; i < times; i++) {
                        exec(node.body(), depth + 1);
                    }
                }
                case IF_OBSTACLE -> exec(obstacleAhead() ? node.then() : node.otherwise(), depth + 1);
                default -> throw new IllegalStateException("Khối lạ: " + node.type());
            }
        }
    }

    /** FORWARD đi 1 ô; JUMP đi 2 ô, ô giữa là thùng hay nước thì qua được, cây thì không. */
    private void move(Node node, int distance) {
        int tx = x + DX[dir] * distance;
        int ty = y + DY[dir] * distance;
        if (distance == 2) {
            int mx = x + DX[dir];
            int my = y + DY[dir];
            if (inside(mx, my) && cells[my][mx] == 'T') {
                throw error("HIT_TREE", node.id());
            }
            if (!inside(mx, my)) {
                throw error("OUT_OF_GRID", node.id());
            }
        }
        if (!inside(tx, ty)) {
            throw error("OUT_OF_GRID", node.id());
        }
        switch (cells[ty][tx]) {
            case 'B' -> throw error("HIT_CRATE", node.id());
            case 'T' -> throw error("HIT_TREE", node.id());
            case '~' -> throw error("WATER", node.id());
            default -> {
                x = tx;
                y = ty;
            }
        }
    }

    private boolean obstacleAhead() {
        int tx = x + DX[dir];
        int ty = y + DY[dir];
        return !inside(tx, ty) || cells[ty][tx] == 'B' || cells[ty][tx] == 'T' || cells[ty][tx] == '~';
    }

    private boolean inside(int cx, int cy) {
        return cx >= 0 && cy >= 0 && cx < width && cy < height;
    }

    private RunError error(String reason, String blockId) {
        return new RunError(new Failure(steps, blockId, x, y, reason));
    }
}
