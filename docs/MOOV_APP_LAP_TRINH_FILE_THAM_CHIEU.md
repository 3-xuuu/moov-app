# Moov App: các file tham chiếu cho bài lập trình

Tài liệu này ghi lại nội dung các file đã gửi để làm 3 dạng bài lập trình còn lại. Đường dẫn tính từ thư mục `moov-app/`.

## Nút "Chạy thử" của bài lập trình chạy ở đâu

Nút "Chạy thử" (bài lập trình Robot, `CODE_GRID`) chạy **hoàn toàn ở trình duyệt**, không gọi server.

- Nút nằm trong màn hình soạn bài của giáo viên: `web/src/features/activities/code-grid/Editor.tsx`. Hàm `test()` gọi `runGrid(content.rows, starBlocks, content.sampleSolution)` rồi lưu kết quả vào state `tested` để hiện lên màn hình.
- `runGrid` nằm ở `web/src/features/activities/code-grid/gridRunner.ts`. Đó là bộ chạy TypeScript, chỉ dùng để vẽ hoạt hình và báo lỗi tức thì.
- Điểm thật do server chấm bằng `GridRunner.java`. Hai bộ chạy phải cho cùng kết quả và dùng chung các ca mẫu trong `cases.json` (JUnit `GridRunnerTest` và `web/e2e/grid-runner.spec.ts`). Đổi luật ở một bên thì phải đổi cả bên kia và thêm ca mẫu.
- Khi giáo viên bấm lưu, server chạy lại lời giải mẫu bằng `GridRunner` trong `ActivityCodec.checkCodeGrid`. Bài không giải được sẽ bị từ chối.
- Khi học sinh nộp, `ActivityScorer` chấm bằng `GridRunner` (tất định, trần 1.000 bước). Server không tin kết quả từ client.

Các dạng khác không dùng chung đường này:

- Lập trình bằng chữ (`CODE_TEXT`, B27): chạy mã ở trình duyệt, chạy thử nhiều lần. Thư mục `web/src/features/activities/code-text`.
- Xưởng App (`APP_BUILDER`, B28): server KHÔNG chạy dự án, chỉ kiểm chặt JSON bằng `AppProjects`. Chạy thử trên máy thứ hai qua mã `MV-XXXX` và SSE (`WorkshopService`, `web/src/features/workshop/AppPreviewScreen.tsx`).

## Danh sách file

| File | Đường dẫn | Vai trò |
|---|---|---|
| `GridRunner.java` | `api/src/main/java/com/moovpark/moovapp/content/internal/activity/GridRunner.java` | Bộ chạy lưới phía server, nguồn chấm điểm |
| `GridPrograms.java` | `api/src/main/java/com/moovpark/moovapp/content/internal/activity/GridPrograms.java` | Kiểm lưới và cây chương trình |
| `cases.json` | `api/src/test/resources/grid-cases/cases.json` | Ca mẫu dùng chung cho Java và TypeScript |
| `AppProjects.java` | `api/src/main/java/com/moovpark/moovapp/content/internal/activity/AppProjects.java` | Kiểm chặt JSON dự án Xưởng App |
| `model.ts` (trình soạn bài) | `web/src/features/activities/editor/model.ts` | Kiểu dữ liệu và hàm chuyển đổi của trình soạn mọi loại bài, gồm `CODE_GRID`, `CODE_TEXT`, `APP_BUILDER` |
| `model.ts` (Xưởng App) | `web/src/features/workshop/model.ts` | Mô hình dự án Xưởng App phía học sinh, đi cùng `AppProjects.java` |

Trong repo có thêm `model.ts` ở `student/ui/exam` và `student/ui/map`. Hai file đó không liên quan đến bài lập trình nên không đưa vào.

## `GridRunner.java`

`api/src/main/java/com/moovpark/moovapp/content/internal/activity/GridRunner.java`

````java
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

````

## `GridPrograms.java`

`api/src/main/java/com/moovpark/moovapp/content/internal/activity/GridPrograms.java`

````java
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

````

## `cases.json`

`api/src/test/resources/grid-cases/cases.json`

````json
[
 {
  "name": "đi thẳng tới đích, không vượt mốc khối: 3 sao",
  "rows": [
   ">.*"
  ],
  "starBlocks": 2,
  "program": [
   {
    "id": "a",
    "type": "FORWARD"
   },
   {
    "id": "b",
    "type": "FORWARD"
   }
  ],
  "expected": {
   "reached": true,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 2,
   "steps": 2,
   "stars": 3,
   "error": null
  }
 },
 {
  "name": "đi tới đích nhưng vượt mốc khối: 2 sao",
  "rows": [
   ">.*"
  ],
  "starBlocks": 1,
  "program": [
   {
    "id": "a",
    "type": "FORWARD"
   },
   {
    "id": "b",
    "type": "FORWARD"
   }
  ],
  "expected": {
   "reached": true,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 2,
   "steps": 2,
   "stars": 2,
   "error": null
  }
 },
 {
  "name": "dừng giữa đường: chưa về đích",
  "rows": [
   ">.*"
  ],
  "starBlocks": 2,
  "program": [
   {
    "id": "a",
    "type": "FORWARD"
   }
  ],
  "expected": {
   "reached": false,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 1,
   "steps": 1,
   "stars": 0,
   "error": {
    "step": 1,
    "blockId": "a",
    "x": 1,
    "y": 0,
    "reason": "GOAL_NOT_REACHED"
   }
  }
 },
 {
  "name": "chương trình rỗng: chưa về đích",
  "rows": [
   ">*"
  ],
  "starBlocks": 2,
  "program": [],
  "expected": {
   "reached": false,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 0,
   "steps": 0,
   "stars": 0,
   "error": {
    "step": 0,
    "blockId": null,
    "x": 0,
    "y": 0,
    "reason": "GOAL_NOT_REACHED"
   }
  }
 },
 {
  "name": "lặp 2 lần: khối lặp cũng tính một bước",
  "rows": [
   ">.*"
  ],
  "starBlocks": 2,
  "program": [
   {
    "id": "r",
    "type": "REPEAT",
    "times": 2,
    "body": [
     {
      "id": "f",
      "type": "FORWARD"
     }
    ]
   }
  ],
  "expected": {
   "reached": true,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 2,
   "steps": 3,
   "stars": 3,
   "error": null
  }
 },
 {
  "name": "lặp 0 lần: không chạy phần thân",
  "rows": [
   ">.*"
  ],
  "starBlocks": 4,
  "program": [
   {
    "id": "r",
    "type": "REPEAT",
    "times": 0,
    "body": [
     {
      "id": "f0",
      "type": "FORWARD"
     }
    ]
   },
   {
    "id": "a",
    "type": "FORWARD"
   },
   {
    "id": "b",
    "type": "FORWARD"
   }
  ],
  "expected": {
   "reached": true,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 4,
   "steps": 3,
   "stars": 3,
   "error": null
  }
 },
 {
  "name": "ra khỏi lưới",
  "rows": [
   ">.*"
  ],
  "starBlocks": 2,
  "program": [
   {
    "id": "l",
    "type": "TURN_LEFT"
   },
   {
    "id": "f",
    "type": "FORWARD"
   }
  ],
  "expected": {
   "reached": false,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 2,
   "steps": 2,
   "stars": 0,
   "error": {
    "step": 2,
    "blockId": "f",
    "x": 0,
    "y": 0,
    "reason": "OUT_OF_GRID"
   }
  }
 },
 {
  "name": "đâm thùng",
  "rows": [
   ">B*"
  ],
  "starBlocks": 1,
  "program": [
   {
    "id": "f",
    "type": "FORWARD"
   }
  ],
  "expected": {
   "reached": false,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 1,
   "steps": 1,
   "stars": 0,
   "error": {
    "step": 1,
    "blockId": "f",
    "x": 0,
    "y": 0,
    "reason": "HIT_CRATE"
   }
  }
 },
 {
  "name": "đâm cây",
  "rows": [
   ">T*"
  ],
  "starBlocks": 1,
  "program": [
   {
    "id": "f",
    "type": "FORWARD"
   }
  ],
  "expected": {
   "reached": false,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 1,
   "steps": 1,
   "stars": 0,
   "error": {
    "step": 1,
    "blockId": "f",
    "x": 0,
    "y": 0,
    "reason": "HIT_TREE"
   }
  }
 },
 {
  "name": "rơi xuống nước",
  "rows": [
   ">~*"
  ],
  "starBlocks": 1,
  "program": [
   {
    "id": "f",
    "type": "FORWARD"
   }
  ],
  "expected": {
   "reached": false,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 1,
   "steps": 1,
   "stars": 0,
   "error": {
    "step": 1,
    "blockId": "f",
    "x": 0,
    "y": 0,
    "reason": "WATER"
   }
  }
 },
 {
  "name": "nhảy qua thùng",
  "rows": [
   ">B*"
  ],
  "starBlocks": 1,
  "program": [
   {
    "id": "j",
    "type": "JUMP"
   }
  ],
  "expected": {
   "reached": true,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 1,
   "steps": 1,
   "stars": 3,
   "error": null
  }
 },
 {
  "name": "nhảy qua nước",
  "rows": [
   ">~*"
  ],
  "starBlocks": 1,
  "program": [
   {
    "id": "j",
    "type": "JUMP"
   }
  ],
  "expected": {
   "reached": true,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 1,
   "steps": 1,
   "stars": 3,
   "error": null
  }
 },
 {
  "name": "không nhảy qua được cây",
  "rows": [
   ">T*"
  ],
  "starBlocks": 1,
  "program": [
   {
    "id": "j",
    "type": "JUMP"
   }
  ],
  "expected": {
   "reached": false,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 1,
   "steps": 1,
   "stars": 0,
   "error": {
    "step": 1,
    "blockId": "j",
    "x": 0,
    "y": 0,
    "reason": "HIT_TREE"
   }
  }
 },
 {
  "name": "nhảy xuống ô có thùng",
  "rows": [
   ">.B*"
  ],
  "starBlocks": 1,
  "program": [
   {
    "id": "j",
    "type": "JUMP"
   }
  ],
  "expected": {
   "reached": false,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 1,
   "steps": 1,
   "stars": 0,
   "error": {
    "step": 1,
    "blockId": "j",
    "x": 0,
    "y": 0,
    "reason": "HIT_CRATE"
   }
  }
 },
 {
  "name": "nhảy ra khỏi lưới (ô đáp ngoài lưới)",
  "rows": [
   ">*"
  ],
  "starBlocks": 1,
  "program": [
   {
    "id": "j",
    "type": "JUMP"
   }
  ],
  "expected": {
   "reached": false,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 1,
   "steps": 1,
   "stars": 0,
   "error": {
    "step": 1,
    "blockId": "j",
    "x": 0,
    "y": 0,
    "reason": "OUT_OF_GRID"
   }
  }
 },
 {
  "name": "nhảy ra khỏi lưới (ô giữa ngoài lưới)",
  "rows": [
   "*>"
  ],
  "starBlocks": 1,
  "program": [
   {
    "id": "j",
    "type": "JUMP"
   }
  ],
  "expected": {
   "reached": false,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 1,
   "steps": 1,
   "stars": 0,
   "error": {
    "step": 1,
    "blockId": "j",
    "x": 1,
    "y": 0,
    "reason": "OUT_OF_GRID"
   }
  }
 },
 {
  "name": "nhặt đủ xu rồi về đích: 3 sao",
  "rows": [
   ">o*"
  ],
  "starBlocks": 3,
  "program": [
   {
    "id": "a",
    "type": "FORWARD"
   },
   {
    "id": "p",
    "type": "PICK"
   },
   {
    "id": "b",
    "type": "FORWARD"
   }
  ],
  "expected": {
   "reached": true,
   "coins": 1,
   "coinsTotal": 1,
   "blocks": 3,
   "steps": 3,
   "stars": 3,
   "error": null
  }
 },
 {
  "name": "bỏ sót xu: chỉ 1 sao",
  "rows": [
   ">o*"
  ],
  "starBlocks": 3,
  "program": [
   {
    "id": "a",
    "type": "FORWARD"
   },
   {
    "id": "b",
    "type": "FORWARD"
   }
  ],
  "expected": {
   "reached": true,
   "coins": 0,
   "coinsTotal": 1,
   "blocks": 2,
   "steps": 2,
   "stars": 1,
   "error": null
  }
 },
 {
  "name": "nhặt thiếu một xu: 1 sao",
  "rows": [
   ">oo*"
  ],
  "starBlocks": 4,
  "program": [
   {
    "id": "a",
    "type": "FORWARD"
   },
   {
    "id": "p",
    "type": "PICK"
   },
   {
    "id": "b",
    "type": "FORWARD"
   },
   {
    "id": "c",
    "type": "FORWARD"
   }
  ],
  "expected": {
   "reached": true,
   "coins": 1,
   "coinsTotal": 2,
   "blocks": 4,
   "steps": 4,
   "stars": 1,
   "error": null
  }
 },
 {
  "name": "nhặt ở ô không có xu: không làm gì",
  "rows": [
   ">.*"
  ],
  "starBlocks": 3,
  "program": [
   {
    "id": "p",
    "type": "PICK"
   },
   {
    "id": "a",
    "type": "FORWARD"
   },
   {
    "id": "b",
    "type": "FORWARD"
   }
  ],
  "expected": {
   "reached": true,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 3,
   "steps": 3,
   "stars": 3,
   "error": null
  }
 },
 {
  "name": "WAIT không làm gì nhưng tính một bước",
  "rows": [
   ">.*"
  ],
  "starBlocks": 3,
  "program": [
   {
    "id": "w",
    "type": "WAIT"
   },
   {
    "id": "a",
    "type": "FORWARD"
   },
   {
    "id": "b",
    "type": "FORWARD"
   }
  ],
  "expected": {
   "reached": true,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 3,
   "steps": 3,
   "stars": 3,
   "error": null
  }
 },
 {
  "name": "rẽ phải rồi đi xuống",
  "rows": [
   ">..",
   "...",
   "..*"
  ],
  "starBlocks": 5,
  "program": [
   {
    "id": "a",
    "type": "FORWARD"
   },
   {
    "id": "b",
    "type": "FORWARD"
   },
   {
    "id": "r",
    "type": "TURN_RIGHT"
   },
   {
    "id": "c",
    "type": "FORWARD"
   },
   {
    "id": "d",
    "type": "FORWARD"
   }
  ],
  "expected": {
   "reached": true,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 5,
   "steps": 5,
   "stars": 3,
   "error": null
  }
 },
 {
  "name": "bắt đầu hướng bắc, lặp đi lên",
  "rows": [
   "*..",
   "...",
   "^.."
  ],
  "starBlocks": 2,
  "program": [
   {
    "id": "r",
    "type": "REPEAT",
    "times": 2,
    "body": [
     {
      "id": "f",
      "type": "FORWARD"
     }
    ]
   }
  ],
  "expected": {
   "reached": true,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 2,
   "steps": 3,
   "stars": 3,
   "error": null
  }
 },
 {
  "name": "bốn lần quay trái trở về hướng cũ",
  "rows": [
   ">*"
  ],
  "starBlocks": 4,
  "program": [
   {
    "id": "l1",
    "type": "TURN_LEFT"
   },
   {
    "id": "l2",
    "type": "TURN_LEFT"
   },
   {
    "id": "l3",
    "type": "TURN_LEFT"
   },
   {
    "id": "l4",
    "type": "TURN_LEFT"
   },
   {
    "id": "f",
    "type": "FORWARD"
   }
  ],
  "expected": {
   "reached": true,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 5,
   "steps": 5,
   "stars": 2,
   "error": null
  }
 },
 {
  "name": "nếu có vật cản: không có thì chạy nhánh else",
  "rows": [
   ">.*"
  ],
  "starBlocks": 4,
  "program": [
   {
    "id": "i",
    "type": "IF_OBSTACLE",
    "then": [
     {
      "id": "t",
      "type": "TURN_LEFT"
     }
    ],
    "else": [
     {
      "id": "e",
      "type": "FORWARD"
     }
    ]
   },
   {
    "id": "a",
    "type": "FORWARD"
   }
  ],
  "expected": {
   "reached": true,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 4,
   "steps": 3,
   "stars": 3,
   "error": null
  }
 },
 {
  "name": "nếu có vật cản: có thùng thì rẽ lên đích",
  "rows": [
   "*.",
   ">B"
  ],
  "starBlocks": 3,
  "program": [
   {
    "id": "i",
    "type": "IF_OBSTACLE",
    "then": [
     {
      "id": "t",
      "type": "TURN_LEFT"
     },
     {
      "id": "f",
      "type": "FORWARD"
     }
    ],
    "else": [
     {
      "id": "w",
      "type": "WAIT"
     }
    ]
   }
  ],
  "expected": {
   "reached": true,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 4,
   "steps": 3,
   "stars": 2,
   "error": null
  }
 },
 {
  "name": "nếu có vật cản không có nhánh else: bỏ qua",
  "rows": [
   ">.*"
  ],
  "starBlocks": 4,
  "program": [
   {
    "id": "i",
    "type": "IF_OBSTACLE",
    "then": [
     {
      "id": "t",
      "type": "FORWARD"
     }
    ]
   },
   {
    "id": "a",
    "type": "FORWARD"
   },
   {
    "id": "b",
    "type": "FORWARD"
   }
  ],
  "expected": {
   "reached": true,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 4,
   "steps": 3,
   "stars": 3,
   "error": null
  }
 },
 {
  "name": "vòng lặp lồng nhau vượt giới hạn bước",
  "rows": [
   ">.*"
  ],
  "starBlocks": 10,
  "program": [
   {
    "id": "r1",
    "type": "REPEAT",
    "times": 10,
    "body": [
     {
      "id": "r2",
      "type": "REPEAT",
      "times": 10,
      "body": [
       {
        "id": "r3",
        "type": "REPEAT",
        "times": 20,
        "body": [
         {
          "id": "w",
          "type": "WAIT"
         }
        ]
       }
      ]
     }
    ]
   }
  ],
  "expected": {
   "reached": false,
   "coins": 0,
   "coinsTotal": 0,
   "blocks": 4,
   "steps": 1001,
   "stars": 0,
   "error": {
    "step": 1001,
    "blockId": "w",
    "x": 0,
    "y": 0,
    "reason": "STEP_LIMIT"
   }
  }
 }
]
````

## `AppProjects.java`

`api/src/main/java/com/moovpark/moovapp/content/internal/activity/AppProjects.java`

````java
package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Dự án Xưởng App (B28): kiểm CHẶT và chuẩn hoá JSON của một dự án, và chấm rubric. Dự án gồm {@code design} ({@code {components: [...]}}, danh sách phẳng, thứ tự là thứ tự hiện)
 * và {@code blocks} (danh sách khối cấp cao: {@code declare} biến toàn cục và {@code event} trình xử lý sự kiện, mỗi cái có cây lệnh). Mọi thứ nằm trong danh sách cho phép: loại
 * thành phần, thuộc tính (kiểu và khoảng giá trị), sự kiện, phương thức, loại khối. KHÔNG có khối gọi mạng hay chạy mã (bộ chạy ở web không dùng {@code eval}). Kết quả là bản dựng LẠI
 * từ các trường đã kiểm (không giữ trường lạ), nên cỡ lưu trữ bị chặn thật. Hàm thuần, tất định, không đụng DB: dùng chung cho nội dung bài (dự án mẫu), lúc nộp và lúc tự lưu.
 *
 * <p>Giới hạn: {@link #MAX_BYTES} byte JSON, {@link #MAX_COMPONENTS} thành phần, {@link #MAX_BLOCKS} khối, độ sâu {@link #MAX_DEPTH}. Media (ảnh, âm thanh) chỉ lấy từ danh sách của bài:
 * em không tải file lên.</p>
 */
public final class AppProjects {

    public static final int MAX_BYTES = 200_000;
    public static final int MAX_COMPONENTS = 100;
    public static final int MAX_BLOCKS = 500;
    public static final int MAX_DEPTH = 24;
    static final int MAX_TEXT = 500;

    /** Lỗi nội dung dự án (câu tiếng Việt cho người dùng). */
    public static final class Invalid extends Exception {
        public Invalid(String message) {
            super(message);
        }
    }

    /** Dự án đã chuẩn hoá và các số liệu cho rubric. {@code events} có dạng {@code Button.Click}. */
    public record Checked(ObjectNode design, ArrayNode blocks, int blockCount, Set<String> componentTypes, Set<String> events) {
    }

    private static final JsonNodeFactory F = JsonNodeFactory.instance;
    private static final Pattern ID = Pattern.compile("[A-Za-z][A-Za-z0-9]{0,24}");
    private static final Pattern VAR = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,24}");
    private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");
    private static final Pattern UUID_PATTERN = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    /** Loại thành phần của màn hình. {@code CONTAINERS} chứa được thành phần khác; {@code HIDDEN} không hiện trên màn hình (chỉ ở gốc). */
    public static final Set<String> TYPES = Set.of("Button", "Label", "Image", "TextBox", "HorizontalArrangement", "VerticalArrangement", "Sound", "Timer", "ShakeSensor");
    static final Set<String> CONTAINERS = Set.of("HorizontalArrangement", "VerticalArrangement");
    static final Set<String> HIDDEN = Set.of("Sound", "Timer", "ShakeSensor");

    private enum Kind {TEXT, HINT, BOOL, INT, COLOR, IMAGE, AUDIO}

    private record Prop(Kind kind, int min, int max, boolean writable) {
    }

    private static Prop text(boolean writable) {
        return new Prop(Kind.TEXT, 0, MAX_TEXT, writable);
    }

    private static final Map<String, Map<String, Prop>> PROPS = Map.of(
            "Button", Map.of("Text", text(true), "Enabled", new Prop(Kind.BOOL, 0, 0, true), "BackgroundColor", new Prop(Kind.COLOR, 0, 0, true)),
            "Label", Map.of("Text", text(true), "FontSize", new Prop(Kind.INT, 8, 48, true), "TextColor", new Prop(Kind.COLOR, 0, 0, true)),
            "Image", Map.of("Picture", new Prop(Kind.IMAGE, 0, 0, true), "Width", new Prop(Kind.INT, 10, 400, false), "Height", new Prop(Kind.INT, 10, 400, false)),
            "TextBox", Map.of("Text", text(true), "Hint", new Prop(Kind.HINT, 0, 100, true)),
            "HorizontalArrangement", Map.of(),
            "VerticalArrangement", Map.of(),
            "Sound", Map.of("Source", new Prop(Kind.AUDIO, 0, 0, true)),
            "Timer", Map.of("Interval", new Prop(Kind.INT, 100, 60_000, true), "Enabled", new Prop(Kind.BOOL, 0, 0, true)),
            "ShakeSensor", Map.of("Enabled", new Prop(Kind.BOOL, 0, 0, true)));

    /** Sự kiện của từng loại thành phần ({@code Screen} là màn hình {@code Screen1}). */
    static final Map<String, Set<String>> EVENTS = Map.of("Button", Set.of("Click"), "Timer", Set.of("Tick"), "ShakeSensor", Set.of("Shaking"), "Screen", Set.of("Initialize"),
            "TextBox", Set.of("TextChanged"));
    static final Map<String, Set<String>> METHODS = Map.of("Sound", Set.of("Play", "Stop"));
    static final String SCREEN = "Screen1";

    private static final Set<String> MATH = Set.of("+", "-", "*", "/", "%");
    private static final Set<String> COMPARE = Set.of("==", "!=", "<", "<=", ">", ">=");
    private static final Set<String> LOGIC = Set.of("and", "or");

    private AppProjects() {
    }

    /**
     * Kiểm và chuẩn hoá một dự án.
     *
     * @param imageIds id media ảnh của bài; @param audioIds id media âm thanh của bài (chuỗi UUID chữ thường)
     * @throws Invalid dự án sai luật
     */
    public static Checked check(JsonNode design, JsonNode blocks, Set<String> imageIds, Set<String> audioIds) throws Invalid {
        if (design == null || !design.isObject() || blocks == null || !blocks.isArray()) {
            throw new Invalid("dự án cần design (đối tượng) và blocks (danh sách)");
        }
        if (design.toString().length() + blocks.toString().length() > MAX_BYTES) {
            throw new Invalid("dự án quá lớn (tối đa " + MAX_BYTES / 1000 + " KB)");
        }
        Context ctx = new Context(imageIds, audioIds);
        ObjectNode outDesign = checkDesign(design, ctx);
        ArrayNode outBlocks = checkBlocks(blocks, ctx);
        if (ctx.blockCount > MAX_BLOCKS) {
            throw new Invalid("dự án có quá " + MAX_BLOCKS + " khối");
        }
        // Screen1 luôn có và không phải thành phần em thêm: không tính vào rubric.
        Set<String> types = new LinkedHashSet<>(ctx.types.values());
        types.remove("Screen");
        return new Checked(outDesign, outBlocks, ctx.blockCount, types, ctx.events);
    }

    private static final class Context {
        final Set<String> images;
        final Set<String> audios;
        /** id thành phần sang loại; {@code Screen1} luôn có. */
        final Map<String, String> types = new HashMap<>();
        final Set<String> events = new LinkedHashSet<>();
        final Set<String> variables = new HashSet<>();
        int blockCount;

        Context(Set<String> images, Set<String> audios) {
            this.images = images;
            this.audios = audios;
        }
    }

    // ── Thiết kế ─────────────────────────────────────────────────────────────

    private static ObjectNode checkDesign(JsonNode design, Context ctx) throws Invalid {
        JsonNode list = design.get("components");
        if (list == null || !list.isArray()) {
            throw new Invalid("design.components phải là danh sách");
        }
        if (list.size() > MAX_COMPONENTS) {
            throw new Invalid("dự án có quá " + MAX_COMPONENTS + " thành phần");
        }
        ArrayNode out = F.arrayNode();
        Set<String> containers = new HashSet<>();
        for (JsonNode node : list) {
            if (!node.isObject()) {
                throw new Invalid("thành phần sai định dạng");
            }
            String id = str(node, "id");
            String type = str(node, "type");
            if (id == null || !ID.matcher(id).matches() || id.equals(SCREEN)) {
                throw new Invalid("tên thành phần không hợp lệ (chữ và số, bắt đầu bằng chữ, tối đa 25 ký tự): " + (id == null ? "?" : id));
            }
            if (type == null || !TYPES.contains(type)) {
                throw new Invalid("loại thành phần không có: " + type);
            }
            if (ctx.types.containsKey(id)) {
                throw new Invalid("hai thành phần trùng tên: " + id);
            }
            JsonNode parentNode = node.get("parent");
            String parent = parentNode == null || parentNode.isNull() ? null : parentNode.isTextual() ? parentNode.asText() : "";
            if (parent != null && !containers.contains(parent)) {
                throw new Invalid("thành phần " + id + " phải nằm trong một khối xếp ngang hay dọc đã khai trước nó");
            }
            if (parent != null && HIDDEN.contains(type)) {
                throw new Invalid("thành phần ẩn " + id + " không đặt trong khối xếp được");
            }
            ObjectNode props = checkProps(id, type, node.get("props"), ctx);
            ObjectNode canonical = out.addObject();
            canonical.put("id", id);
            canonical.put("type", type);
            if (parent == null) {
                canonical.putNull("parent");
            } else {
                canonical.put("parent", parent);
            }
            canonical.set("props", props);
            ctx.types.put(id, type);
            if (CONTAINERS.contains(type)) {
                containers.add(id);
            }
        }
        ctx.types.put(SCREEN, "Screen");
        ObjectNode result = F.objectNode();
        result.set("components", out);
        return result;
    }

    private static ObjectNode checkProps(String id, String type, JsonNode props, Context ctx) throws Invalid {
        ObjectNode out = F.objectNode();
        if (props == null || props.isNull()) {
            return out;
        }
        if (!props.isObject()) {
            throw new Invalid("thuộc tính của " + id + " sai định dạng");
        }
        Map<String, Prop> allowed = PROPS.get(type);
        for (Iterator<Map.Entry<String, JsonNode>> it = props.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> entry = it.next();
            Prop prop = allowed.get(entry.getKey());
            if (prop == null) {
                throw new Invalid(id + " không có thuộc tính " + entry.getKey());
            }
            out.set(entry.getKey(), value(id + "." + entry.getKey(), prop, entry.getValue(), ctx));
        }
        return out;
    }

    private static JsonNode value(String where, Prop prop, JsonNode v, Context ctx) throws Invalid {
        switch (prop.kind()) {
            case TEXT, HINT -> {
                if (!v.isTextual() || v.asText().length() > prop.max() || hasBadChars(v.asText())) {
                    throw new Invalid(where + " phải là chữ tối đa " + prop.max() + " ký tự, không có ký tự điều khiển");
                }
                return F.textNode(v.asText());
            }
            case BOOL -> {
                if (!v.isBoolean()) {
                    throw new Invalid(where + " phải là đúng hoặc sai");
                }
                return F.booleanNode(v.asBoolean());
            }
            case INT -> {
                if (!v.isIntegralNumber() || v.asLong() < prop.min() || v.asLong() > prop.max()) {
                    throw new Invalid(where + " phải là số nguyên từ " + prop.min() + " đến " + prop.max());
                }
                return F.numberNode(v.asInt());
            }
            case COLOR -> {
                if (!v.isTextual() || !COLOR.matcher(v.asText()).matches()) {
                    throw new Invalid(where + " phải là màu dạng #rrggbb");
                }
                return F.textNode(v.asText().toLowerCase());
            }
            case IMAGE, AUDIO -> {
                Set<String> media = prop.kind() == Kind.IMAGE ? ctx.images : ctx.audios;
                if (!v.isTextual() || !UUID_PATTERN.matcher(v.asText()).matches() || !media.contains(v.asText())) {
                    throw new Invalid(where + " chỉ chọn được " + (prop.kind() == Kind.IMAGE ? "ảnh" : "âm thanh") + " có sẵn của bài");
                }
                return F.textNode(v.asText());
            }
        }
        throw new IllegalStateException();
    }

    // ── Khối ─────────────────────────────────────────────────────────────────

    private static ArrayNode checkBlocks(JsonNode blocks, Context ctx) throws Invalid {
        ArrayNode out = F.arrayNode();
        // Biến toàn cục khai trước mọi trình xử lý (khối `declare` đứng đâu trong danh sách cũng được): gom tên trước khi kiểm cây lệnh.
        for (JsonNode node : blocks) {
            if (node.isObject() && "declare".equals(str(node, "type"))) {
                String name = str(node, "name");
                if (name == null || !VAR.matcher(name).matches()) {
                    throw new Invalid("tên biến không hợp lệ");
                }
                if (!ctx.variables.add(name)) {
                    throw new Invalid("hai biến trùng tên: " + name);
                }
            }
        }
        Set<String> handlers = new HashSet<>();
        for (JsonNode node : blocks) {
            if (!node.isObject()) {
                throw new Invalid("khối sai định dạng");
            }
            ctx.blockCount++;
            String type = str(node, "type");
            if ("declare".equals(type)) {
                ObjectNode declare = out.addObject();
                declare.put("type", "declare");
                declare.put("name", str(node, "name"));
                declare.set("value", expr(node.get("value"), ctx, 1));
            } else if ("event".equals(type)) {
                String component = str(node, "component");
                String event = str(node, "event");
                String componentType = component == null ? null : ctx.types.get(component);
                if (componentType == null || event == null || !EVENTS.getOrDefault(componentType, Set.of()).contains(event)) {
                    throw new Invalid("sự kiện không có: " + component + "." + event);
                }
                if (!handlers.add(component + "." + event)) {
                    throw new Invalid("hai trình xử lý cho cùng sự kiện " + component + "." + event);
                }
                ctx.events.add(componentType + "." + event);
                ObjectNode handler = out.addObject();
                handler.put("type", "event");
                handler.put("component", component);
                handler.put("event", event);
                handler.set("body", statements(node.get("body"), ctx, 1));
            } else {
                throw new Invalid("khối cấp cao phải là khai báo biến hay trình xử lý sự kiện");
            }
        }
        return out;
    }

    private static ArrayNode statements(JsonNode list, Context ctx, int depth) throws Invalid {
        if (list == null || !list.isArray()) {
            throw new Invalid("thân khối phải là danh sách lệnh");
        }
        if (depth > MAX_DEPTH) {
            throw new Invalid("khối lồng nhau quá sâu (tối đa " + MAX_DEPTH + " tầng)");
        }
        ArrayNode out = F.arrayNode();
        for (JsonNode node : list) {
            if (!node.isObject()) {
                throw new Invalid("lệnh sai định dạng");
            }
            ctx.blockCount++;
            if (ctx.blockCount > MAX_BLOCKS) {
                throw new Invalid("dự án có quá " + MAX_BLOCKS + " khối");
            }
            String type = str(node, "type");
            ObjectNode stmt = out.addObject();
            stmt.put("type", type == null ? "" : type);
            switch (type == null ? "" : type) {
                case "set_prop" -> {
                    String component = str(node, "component");
                    String prop = str(node, "prop");
                    Prop def = propOf(component, prop, ctx);
                    if (!def.writable()) {
                        throw new Invalid("không đặt được thuộc tính " + component + "." + prop + " khi chạy");
                    }
                    stmt.put("component", component);
                    stmt.put("prop", prop);
                    stmt.set("value", expr(node.get("value"), ctx, depth + 1));
                }
                case "call" -> {
                    String component = str(node, "component");
                    String method = str(node, "method");
                    String componentType = component == null ? null : ctx.types.get(component);
                    if (componentType == null || method == null || !METHODS.getOrDefault(componentType, Set.of()).contains(method)) {
                        throw new Invalid("phương thức không có: " + component + "." + method);
                    }
                    stmt.put("component", component);
                    stmt.put("method", method);
                }
                case "if" -> {
                    stmt.set("cond", expr(node.get("cond"), ctx, depth + 1));
                    stmt.set("then", statements(node.get("then"), ctx, depth + 1));
                    stmt.set("else", node.has("else") && !node.get("else").isNull() ? statements(node.get("else"), ctx, depth + 1) : F.arrayNode());
                }
                case "repeat" -> {
                    stmt.set("times", expr(node.get("times"), ctx, depth + 1));
                    stmt.set("body", statements(node.get("body"), ctx, depth + 1));
                }
                case "while" -> {
                    stmt.set("cond", expr(node.get("cond"), ctx, depth + 1));
                    stmt.set("body", statements(node.get("body"), ctx, depth + 1));
                }
                case "set_var" -> {
                    String name = variable(node, ctx);
                    stmt.put("name", name);
                    stmt.set("value", expr(node.get("value"), ctx, depth + 1));
                }
                case "list_add" -> {
                    String name = variable(node, ctx);
                    stmt.put("name", name);
                    stmt.set("item", expr(node.get("item"), ctx, depth + 1));
                }
                default -> throw new Invalid("loại lệnh không có: " + type);
            }
        }
        return out;
    }

    private static JsonNode expr(JsonNode node, Context ctx, int depth) throws Invalid {
        if (node == null || !node.isObject()) {
            throw new Invalid("thiếu giá trị của một khối");
        }
        if (depth > MAX_DEPTH) {
            throw new Invalid("khối lồng nhau quá sâu (tối đa " + MAX_DEPTH + " tầng)");
        }
        ctx.blockCount++;
        if (ctx.blockCount > MAX_BLOCKS) {
            throw new Invalid("dự án có quá " + MAX_BLOCKS + " khối");
        }
        String type = str(node, "type");
        ObjectNode out = F.objectNode();
        out.put("type", type == null ? "" : type);
        switch (type == null ? "" : type) {
            case "num" -> {
                JsonNode v = node.get("value");
                if (v == null || !v.isNumber() || !Double.isFinite(v.asDouble()) || Math.abs(v.asDouble()) > 1e12) {
                    throw new Invalid("số không hợp lệ");
                }
                out.set("value", v.isIntegralNumber() ? F.numberNode(v.asLong()) : F.numberNode(v.asDouble()));
            }
            case "text" -> {
                JsonNode v = node.get("value");
                if (v == null || !v.isTextual() || v.asText().length() > MAX_TEXT || hasBadChars(v.asText())) {
                    throw new Invalid("chữ trong khối tối đa " + MAX_TEXT + " ký tự, không có ký tự điều khiển");
                }
                out.put("value", v.asText());
            }
            case "bool" -> {
                JsonNode v = node.get("value");
                if (v == null || !v.isBoolean()) {
                    throw new Invalid("giá trị đúng sai không hợp lệ");
                }
                out.put("value", v.asBoolean());
            }
            case "get_prop" -> {
                String component = str(node, "component");
                String prop = str(node, "prop");
                propOf(component, prop, ctx);
                out.put("component", component);
                out.put("prop", prop);
            }
            case "get_var" -> out.put("name", variable(node, ctx));
            case "math" -> {
                String op = str(node, "op");
                if (op == null || !MATH.contains(op)) {
                    throw new Invalid("phép tính không có: " + op);
                }
                out.put("op", op);
                out.set("a", expr(node.get("a"), ctx, depth + 1));
                out.set("b", expr(node.get("b"), ctx, depth + 1));
            }
            case "compare" -> {
                String op = str(node, "op");
                if (op == null || !COMPARE.contains(op)) {
                    throw new Invalid("phép so sánh không có: " + op);
                }
                out.put("op", op);
                out.set("a", expr(node.get("a"), ctx, depth + 1));
                out.set("b", expr(node.get("b"), ctx, depth + 1));
            }
            case "logic" -> {
                String op = str(node, "op");
                if (op == null || !LOGIC.contains(op)) {
                    throw new Invalid("phép logic không có: " + op);
                }
                out.put("op", op);
                out.set("a", expr(node.get("a"), ctx, depth + 1));
                out.set("b", expr(node.get("b"), ctx, depth + 1));
            }
            case "not", "text_length", "list_length" -> out.set("a", expr(node.get("a"), ctx, depth + 1));
            case "join" -> {
                JsonNode parts = node.get("parts");
                if (parts == null || !parts.isArray() || parts.isEmpty() || parts.size() > 10) {
                    throw new Invalid("khối nối chữ cần từ 1 đến 10 phần");
                }
                ArrayNode list = out.putArray("parts");
                for (JsonNode part : parts) {
                    list.add(expr(part, ctx, depth + 1));
                }
            }
            case "random_int" -> {
                out.set("from", expr(node.get("from"), ctx, depth + 1));
                out.set("to", expr(node.get("to"), ctx, depth + 1));
            }
            case "list_create" -> {
                JsonNode items = node.get("items");
                if (items == null || !items.isArray() || items.size() > 50) {
                    throw new Invalid("danh sách tối đa 50 phần tử");
                }
                ArrayNode list = out.putArray("items");
                for (JsonNode item : items) {
                    list.add(expr(item, ctx, depth + 1));
                }
            }
            case "list_get" -> {
                out.put("name", variable(node, ctx));
                out.set("index", expr(node.get("index"), ctx, depth + 1));
            }
            default -> throw new Invalid("loại khối giá trị không có: " + type);
        }
        return out;
    }

    private static Prop propOf(String component, String prop, Context ctx) throws Invalid {
        String type = component == null ? null : ctx.types.get(component);
        Prop def = type == null || prop == null ? null : PROPS.getOrDefault(type, Map.of()).get(prop);
        if (def == null) {
            throw new Invalid("thuộc tính không có: " + component + "." + prop);
        }
        return def;
    }

    private static String variable(JsonNode node, Context ctx) throws Invalid {
        String name = str(node, "name");
        if (name == null || !ctx.variables.contains(name)) {
            throw new Invalid("biến chưa khai báo: " + name);
        }
        return name;
    }

    /**
     * Chữ có ký tự mà Postgres (jsonb) từ chối hay không nên có trong chữ của em: ký tự điều khiển (trừ xuống dòng và tab, kể cả U+0000) và surrogate lẻ. Từ chối ở đây để trả 400
     * dễ hiểu thay vì 500 lúc ghi DB.
     */
    static boolean hasBadChars(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c < 0x20 && c != '\n' && c != '\t') || c == 0x7F) {
                return true;
            }
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= text.length() || !Character.isLowSurrogate(text.charAt(i + 1))) {
                    return true;
                }
                i++;
            } else if (Character.isLowSurrogate(c)) {
                return true;
            }
        }
        return false;
    }

    private static String str(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v != null && v.isTextual() ? v.asText() : null;
    }

    // ── Rubric ───────────────────────────────────────────────────────────────

    /** Một điều kiện của rubric và có đạt không. {@code kind}: {@code component}, {@code event} hay {@code blocks}. */
    public record RubricCheck(String kind, String name, boolean ok) {
    }

    /**
     * Chấm rubric trên dự án đã kiểm, tất định: mỗi thành phần bắt buộc, mỗi sự kiện bắt buộc ({@code Button.Click}) và (nếu {@code minBlocks > 0}) số khối tối thiểu là một
     * điều kiện; điểm là tỉ lệ điều kiện đạt (không có điều kiện nào thì 1: dự án hợp lệ là đủ).
     */
    public static List<RubricCheck> rubric(Checked project, List<String> requiredComponents, List<String> requiredEvents, int minBlocks) {
        List<RubricCheck> checks = new ArrayList<>();
        for (String type : requiredComponents) {
            checks.add(new RubricCheck("component", type, project.componentTypes().contains(type)));
        }
        for (String event : requiredEvents) {
            checks.add(new RubricCheck("event", event, project.events().contains(event)));
        }
        if (minBlocks > 0) {
            checks.add(new RubricCheck("blocks", Integer.toString(minBlocks), project.blockCount() >= minBlocks));
        }
        return checks;
    }
}

````

## `model.ts (trình soạn bài)`

`web/src/features/activities/editor/model.ts`

````ts
import { checkBlocks, type ComponentType, type Project } from '../../workshop/model';
import { isRecord } from '../types';
import { ALL_BLOCKS, countBlocks, countCoins, runGrid, type BlockType, type ProgramNode } from '../code-grid/gridRunner';

/**
 * Mô hình dữ liệu của trình soạn bài tập (bản CÓ ĐÁP ÁN, chỉ giáo viên thấy). Hình dạng khớp `ActivityContent` ở api; api vẫn
 * kiểm tra lại mọi thứ (`ActivityCodec`), nên ở đây chỉ cần đủ để sửa và gửi lên đúng.
 *
 * Mỗi mục trong danh sách có `_k`: khoá React cục bộ (danh sách khối, thẻ, chỗ trống không có id riêng ở api). `_k` không bao giờ
 * gửi lên (`serialize` bỏ đi): api từ chối trường lạ. Số (đáp số, sai số) giữ dạng chuỗi lúc sửa để gõ dở "1," hay "-" không mất.
 */

export const ACTIVITY_TYPES = ['CONTENT', 'FLASHCARD', 'MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC', 'DIALOGUE', 'WRITING', 'SPEAKING', 'CODE_GRID', 'PASSAGE', 'CODE_TEXT', 'APP_BUILDER'] as const;
export type ActivityType = (typeof ACTIVITY_TYPES)[number];

/** Loại thêm được vào bài học: bài viết (WRITING, không chấm) chỉ có trong đề thi, bài lập trình Robot (CODE_GRID) và lập trình bằng chữ (CODE_TEXT) không có trong đề thi (api `ActivityService.checkExamRules`). */
export function typesFor(exam: boolean): ActivityType[] {
  return exam ? ACTIVITY_TYPES.filter((type) => type !== 'CODE_GRID' && type !== 'CODE_TEXT' && type !== 'APP_BUILDER') : ACTIVITY_TYPES.filter((type) => type !== 'WRITING');
}

/** Loại giáo viên bật được Auto-Hint (gợi ý AI khi em làm sai): chỉ loại có đáp án máy chấm được, và chỉ ngoài đề thi (api `ActivityService.checkHint`). */
export function isHintable(type: ActivityType, exam: boolean): boolean {
  return !exam && (type === 'MCQ' || type === 'FILL_BLANK' || type === 'NUMERIC');
}

export function isActivityType(value: unknown): value is ActivityType {
  return typeof value === 'string' && ACTIVITY_TYPES.some((type) => type === value);
}

/** Loại có chấm điểm: chỉ loại này có ô điểm (khớp `ActivityType.scored()` ở api: bài viết lưu cho giáo viên đọc, 0 điểm). */
export function isGraded(type: ActivityType): boolean {
  return type !== 'CONTENT' && type !== 'FLASHCARD' && type !== 'WRITING';
}

type Keyed = { _k: string };

export type PassageKind = 'MCQ' | 'TFNG' | 'FILL';
export type PassageTfng = 'TRUE' | 'FALSE' | 'NOT_GIVEN';
export type EPassageQuestion = Keyed & {
  id: string;
  kind: PassageKind;
  prompt: string;
  options: (Keyed & { id: string; text: string; correct: boolean })[];
  multiple: boolean;
  tfng: PassageTfng;
  fillAnswers: string;
  caseSensitive: boolean;
};

export type EBlock = Keyed &
  (
    | { type: 'TEXT'; markdown: string }
    | { type: 'IMAGE'; mediaId: string; alt: string }
    | { type: 'AUDIO'; mediaId: string }
    | { type: 'VIDEO'; url: string }
    // Biểu thức mỗi dòng một cái; khoảng giữ dạng chuỗi lúc gõ, đổi thành số khi gửi.
    | { type: 'GRAPH'; expressions: string; xMin: string; xMax: string; yMin: string; yMax: string }
  );

export type EContent =
  | { type: 'CONTENT'; blocks: EBlock[] }
  | { type: 'FLASHCARD'; cards: (Keyed & { id: string; front: string; back: string; phonetic: string; example: string; imageMediaId: string; audioMediaId: string })[] }
  | { type: 'MCQ'; prompt: EBlock[]; options: (Keyed & { id: string; text: string; correct: boolean })[]; multiple: boolean; explanation: string }
  | { type: 'FILL_BLANK'; text: string; blanks: (Keyed & { answers: string[]; caseSensitive: boolean })[]; explanation: string }
  | { type: 'MATCH'; pairs: (Keyed & { id: string; left: string; right: string; leftImageMediaId: string })[]; explanation: string }
  | { type: 'ORDER'; items: (Keyed & { id: string; text: string })[]; explanation: string }
  | { type: 'NUMERIC'; prompt: EBlock[]; answer: string; tolerance: string; unit: string; explanation: string }
  | { type: 'DIALOGUE'; partnerName: string; turns: ETurn[]; explanation: string }
  // Số từ tối đa chỉ là gợi ý cho học sinh (api không chặn theo số từ); giữ chuỗi lúc gõ, trống là không giới hạn.
  | { type: 'WRITING'; prompt: EBlock[]; maxWords: string }
  // Luyện nói: đề bài tuỳ chọn và các câu em đọc thành tiếng (công khai, không có đáp án); giọng mẫu của giáo viên tuỳ chọn.
  | { type: 'SPEAKING'; prompt: EBlock[]; sentences: (Keyed & { id: string; text: string; audioMediaId: string })[] }
  // Lập trình Robot (B24): lưới là danh sách chuỗi (ký tự ô theo `GridRunner`), khối cho phép, hai mốc giữ dạng chuỗi lúc gõ, lời giải mẫu là cây khối (ĐÁP ÁN, chỉ Studio thấy).
  // Bài đọc kèm câu con (B25): phần đề (khối chữ, ảnh, audio) và tối đa 15 câu con. Đáp án điền từ giữ mỗi dòng một đáp án chấp nhận được lúc gõ.
  | { type: 'PASSAGE'; blocks: EBlock[]; questions: EPassageQuestion[]; explanation: string }
  // Lập trình bằng chữ (B27): đề, ngôn ngữ, mã khởi đầu, giờ mỗi test (chuỗi lúc gõ), bộ test (đầu vào, đầu ra mong đợi, ẩn), lời giải mẫu (ĐÁP ÁN, chỉ Studio thấy).
  // `verified`: lời giải mẫu đã chạy ĐÚNG hết bộ test ở trình duyệt này (server không chạy mã nên không kiểm được); chỉ ở editor, không gửi lên api; sửa bất cứ gì liên quan thì về false.
  // Xưởng App (B28, A14): dự án mẫu (điểm xuất phát của học sinh), rubric (thành phần, sự kiện bắt buộc, số khối tối thiểu giữ dạng chuỗi lúc gõ) và media của bài (id; học sinh chỉ chọn được những media này).
  | { type: 'APP_BUILDER'; prompt: EBlock[]; project: Project; requiredComponents: ComponentType[]; requiredEvents: string[]; minBlocks: string; imageMediaIds: string[]; audioMediaIds: string[]; explanation: string }
  | { type: 'CODE_TEXT'; prompt: EBlock[]; language: 'PYTHON' | 'JAVASCRIPT'; starterCode: string; timeLimitSeconds: string; tests: ECodeTest[]; sampleSolution: string; explanation: string; verified: boolean }
  | { type: 'CODE_GRID'; prompt: EBlock[]; rows: string[]; allowedBlocks: BlockType[]; maxBlocks: string; starBlocks: string; sampleSolution: ProgramNode[]; explanation: string };

/**
 * Một lượt của hội thoại (api `ActivityContent.Dialogue.Turn`). Lời nhân vật có `text` và audio tuỳ chọn; lượt học sinh chỉ có các
 * câu để chọn (2 tới 4, đúng một câu đúng). Editor giữ cả hai nhóm trường cho mọi lượt, `serialize` chỉ gửi nhóm của người nói.
 */
export type ETurnOption = Keyed & { id: string; text: string; correct: boolean };
export type ETurn = Keyed & { id: string; speaker: 'PARTNER' | 'STUDENT'; text: string; audioMediaId: string; options: ETurnOption[] };

export const DIALOGUE_MAX_TURNS = 20;
export const DIALOGUE_MAX_OPTIONS = 4;
export const WRITING_MAX_WORDS = 2000;
/** Khớp `ActivityContent.Speaking`: tối đa 20 câu, mỗi câu tối đa 200 ký tự. */
export const SPEAKING_MAX_SENTENCES = 20;
export const SPEAKING_MAX_CHARS = 200;
/** Khớp `GridPrograms`: lưới tối đa 10 cột 8 hàng, chương trình tối đa 50 khối. */
export const GRID_MAX_WIDTH = 10;
export const GRID_MAX_HEIGHT = 8;
export const GRID_MAX_BLOCKS = 50;
/** Khớp `ActivityContent.Passage`: tối đa 15 câu con, mỗi câu tối đa 6 đáp án và 10 đáp án điền từ. */
export const PASSAGE_MAX_QUESTIONS = 15;
export const PASSAGE_MAX_OPTIONS = 6;

/** Khoá cục bộ và id ngắn cho mục mới. Id mục của api là `[a-z0-9]{1,12}`: 8 ký tự hex đầu của uuid. */
export const newKey = (): string => crypto.randomUUID();

/** Thẻ từ vựng trống (id để api suy từ mặt trước lúc lưu). */
export const newCard = () => ({ _k: newKey(), id: '', front: '', back: '', phonetic: '', example: '', imageMediaId: '', audioMediaId: '' });
export const newId = (): string => crypto.randomUUID().replaceAll('-', '').slice(0, 8);

/** Một test của bài lập trình bằng chữ (api `ActivityContent.CodeText.TestCase`). */
export type ECodeTest = Keyed & { id: string; input: string; expected: string; hidden: boolean };
export const CODE_MAX = 20_000;
export const CODE_IO_MAX = 2_000;
export const CODE_TESTS_MAX = 20;
/** Trùng `ActivityContent.CodeText.MAX_TOTAL` ở api, trừ phần dự phòng cho đề bài và khung JSON. */
export const CODE_TOTAL_MAX = 100_000;
export const newCodeTest = (): ECodeTest => ({ _k: newKey(), id: newId(), input: '', expected: '', hidden: false });
export const newSentence = () => ({ _k: newKey(), id: newId(), text: '', audioMediaId: '' });

export const newTextBlock = (): EBlock => ({ _k: newKey(), type: 'TEXT', markdown: '' });

export const newOption = (correct: boolean): ETurnOption => ({ _k: newKey(), id: newId(), text: '', correct });
export const newTurn = (speaker: ETurn['speaker']): ETurn => ({
  _k: newKey(),
  id: newId(),
  speaker,
  text: '',
  audioMediaId: '',
  options: speaker === 'STUDENT' ? [newOption(true), newOption(false)] : [],
});

/** Câu con trống của bài đọc: trắc nghiệm có sẵn hai đáp án (đáp án đầu đúng) để form không trống trơn. */
export const newPassageQuestion = (kind: PassageKind): EPassageQuestion => ({
  _k: newKey(),
  id: newId(),
  kind,
  prompt: '',
  options: kind === 'MCQ' ? [{ _k: newKey(), id: newId(), text: '', correct: true }, { _k: newKey(), id: newId(), text: '', correct: false }] : [],
  multiple: false,
  tfng: 'TRUE',
  fillAnswers: '',
  caseSensitive: false,
});

/** Nội dung trống của loại bài mới, đủ số mục tối thiểu để form không trống trơn. */
export function blankContent(type: ActivityType): EContent {
  switch (type) {
    case 'CONTENT':
      return { type, blocks: [newTextBlock()] };
    case 'FLASHCARD':
      return { type, cards: [newCard()] };
    case 'MCQ':
      return {
        type,
        prompt: [newTextBlock()],
        options: [
          { _k: newKey(), id: newId(), text: '', correct: true },
          { _k: newKey(), id: newId(), text: '', correct: false },
        ],
        multiple: false,
        explanation: '',
      };
    case 'FILL_BLANK':
      return { type, text: 'I {{1}} a student.', blanks: [{ _k: newKey(), answers: [''], caseSensitive: false }], explanation: '' };
    case 'MATCH':
      return {
        type,
        pairs: [
          { _k: newKey(), id: newId(), left: '', right: '', leftImageMediaId: '' },
          { _k: newKey(), id: newId(), left: '', right: '', leftImageMediaId: '' },
        ],
        explanation: '',
      };
    case 'ORDER':
      return {
        type,
        items: [
          { _k: newKey(), id: newId(), text: '' },
          { _k: newKey(), id: newId(), text: '' },
        ],
        explanation: '',
      };
    case 'NUMERIC':
      return { type, prompt: [newTextBlock()], answer: '', tolerance: '0', unit: '', explanation: '' };
    case 'DIALOGUE':
      return { type, partnerName: '', turns: [newTurn('PARTNER'), newTurn('STUDENT')], explanation: '' };
    case 'WRITING':
      return { type, prompt: [newTextBlock()], maxWords: '' };
    case 'SPEAKING':
      return { type, prompt: [], sentences: [newSentence()] };
    case 'PASSAGE':
      return { type, blocks: [newTextBlock()], questions: [newPassageQuestion('MCQ')], explanation: '' };
    // Bài mẫu chạy được ngay: cộng hai số bằng Python. `verified: false`: giáo viên phải chạy lời giải mẫu một lần trước khi lưu.
    // Dự án mẫu có sẵn một nút và một nhãn; rubric đòi nút, nhãn và sự kiện bấm nút (giáo viên sửa theo bài).
    case 'APP_BUILDER':
      return {
        type,
        prompt: [newTextBlock()],
        project: {
          design: {
            components: [
              { id: 'Button1', type: 'Button', parent: null, props: { Text: 'Nút', Enabled: true, BackgroundColor: '#2563eb' } },
              { id: 'Label1', type: 'Label', parent: null, props: { Text: 'Nhãn', FontSize: 18, TextColor: '#111827' } },
            ],
          },
          blocks: [],
        },
        requiredComponents: ['Button', 'Label'],
        requiredEvents: ['Button.Click'],
        minBlocks: '3',
        imageMediaIds: [],
        audioMediaIds: [],
        explanation: '',
      };
    case 'CODE_TEXT':
      return {
        type,
        prompt: [newTextBlock()],
        language: 'PYTHON',
        starterCode: '',
        timeLimitSeconds: '3',
        tests: [{ ...newCodeTest(), input: '2 3', expected: '5' }, { ...newCodeTest(), input: '10 20', expected: '30', hidden: true }],
        sampleSolution: 'a, b = map(int, input().split())\nprint(a + b)\n',
        explanation: '',
        verified: false,
      };
    // Lưới mẫu giải được ngay (đi thẳng 4 ô tới đích bằng một khối lặp), để bài mới hợp lệ và lưu được.
    case 'CODE_GRID':
      return {
        type,
        prompt: [newTextBlock()],
        rows: ['>...*', '.....', '.....', '.....'],
        allowedBlocks: ['FORWARD', 'TURN_LEFT', 'TURN_RIGHT', 'REPEAT'],
        maxBlocks: '8',
        starBlocks: '3',
        sampleSolution: [{ id: 'b1', type: 'REPEAT', times: 4, body: [{ id: 'b2', type: 'FORWARD' }] }],
        explanation: '',
      };
  }
}

// ── Đọc từ api ────────────────────────────────────────────────────────────────

function str(value: unknown): string {
  return typeof value === 'string' ? value : '';
}

function items<T>(value: unknown, parse: (entry: Record<string, unknown>) => T | null): T[] | null {
  if (!Array.isArray(value)) return null;
  const out: T[] = [];
  for (const entry of value) {
    const parsed = isRecord(entry) ? parse(entry) : null;
    if (parsed === null) return null;
    out.push(parsed);
  }
  return out;
}

function parseBlock(entry: Record<string, unknown>): EBlock | null {
  const _k = newKey();
  switch (entry.type) {
    case 'TEXT':
      return { _k, type: 'TEXT', markdown: str(entry.markdown) };
    case 'IMAGE':
      return { _k, type: 'IMAGE', mediaId: str(entry.mediaId), alt: str(entry.alt) };
    case 'AUDIO':
      return { _k, type: 'AUDIO', mediaId: str(entry.mediaId) };
    case 'VIDEO':
      return { _k, type: 'VIDEO', url: str(entry.url) };
    case 'GRAPH': {
      const { expressions, xMin, xMax, yMin, yMax } = entry;
      if (!Array.isArray(expressions) || typeof xMin !== 'number' || typeof xMax !== 'number' || typeof yMin !== 'number' || typeof yMax !== 'number') return null;
      return { _k, type: 'GRAPH', expressions: expressions.filter((e): e is string => typeof e === 'string').join('\n'), xMin: String(xMin), xMax: String(xMax), yMin: String(yMin), yMax: String(yMax) };
    }
    default:
      return null;
  }
}

const num = (value: unknown): string => (typeof value === 'number' ? String(value) : '');

/** Dựng state sửa từ JSON của api; hình dạng lạ trả `null` (màn hình báo lỗi, không sửa nhầm). */
export function parseContent(type: ActivityType, raw: unknown): EContent | null {
  if (!isRecord(raw)) return null;
  const explanation = str(raw.explanation);
  switch (type) {
    case 'CONTENT': {
      const blocks = items(raw.blocks, parseBlock);
      return blocks ? { type, blocks } : null;
    }
    case 'FLASHCARD': {
      const cards = items(raw.cards, (c) => ({ _k: newKey(), id: str(c.id), front: str(c.front), back: str(c.back), phonetic: str(c.phonetic), example: str(c.example), imageMediaId: str(c.imageMediaId), audioMediaId: str(c.audioMediaId) }));
      return cards ? { type, cards } : null;
    }
    case 'MCQ': {
      const prompt = items(raw.prompt, parseBlock);
      const options = items(raw.options, (o) => ({ _k: newKey(), id: str(o.id), text: str(o.text), correct: o.correct === true }));
      return prompt && options ? { type, prompt, options, multiple: raw.multiple === true, explanation } : null;
    }
    case 'FILL_BLANK': {
      const blanks = items(raw.blanks, (b) => ({
        _k: newKey(),
        answers: Array.isArray(b.answers) ? b.answers.filter((a): a is string => typeof a === 'string') : [],
        caseSensitive: b.caseSensitive === true,
      }));
      return blanks ? { type, text: str(raw.text), blanks, explanation } : null;
    }
    case 'MATCH': {
      const pairs = items(raw.pairs, (p) => ({ _k: newKey(), id: str(p.id), left: str(p.left), right: str(p.right), leftImageMediaId: str(p.leftImageMediaId) }));
      return pairs ? { type, pairs, explanation } : null;
    }
    case 'ORDER': {
      const list = items(raw.items, (i) => ({ _k: newKey(), id: str(i.id), text: str(i.text) }));
      return list ? { type, items: list, explanation } : null;
    }
    case 'NUMERIC': {
      const prompt = items(raw.prompt, parseBlock);
      return prompt ? { type, prompt, answer: num(raw.answer), tolerance: num(raw.tolerance), unit: str(raw.unit), explanation } : null;
    }
    case 'DIALOGUE': {
      const turns = items(raw.turns, parseTurn);
      return turns ? { type, partnerName: str(raw.partnerName), turns, explanation } : null;
    }
    case 'WRITING': {
      const prompt = items(raw.prompt, parseBlock);
      return prompt ? { type, prompt, maxWords: num(raw.maxWords) } : null;
    }
    case 'SPEAKING': {
      const prompt = raw.prompt === undefined || raw.prompt === null ? [] : items(raw.prompt, parseBlock);
      const sentences = items(raw.sentences, (s) => ({ _k: newKey(), id: str(s.id), text: str(s.text), audioMediaId: str(s.audioMediaId) }));
      return prompt && sentences ? { type, prompt, sentences } : null;
    }
    case 'PASSAGE': {
      const blocks = items(raw.blocks, parseBlock);
      const questions = items(raw.questions, (q): EPassageQuestion | null => {
        if (q.kind !== 'MCQ' && q.kind !== 'TFNG' && q.kind !== 'FILL') return null;
        const options = q.options === undefined || q.options === null ? [] : items(q.options, (o) => ({ _k: newKey(), id: str(o.id), text: str(o.text), correct: o.correct === true }));
        if (!options) return null;
        const tfng: PassageTfng = q.answer === 'FALSE' || q.answer === 'NOT_GIVEN' ? q.answer : 'TRUE';
        const fill = Array.isArray(q.answers) ? q.answers.filter((a): a is string => typeof a === 'string').join('\n') : '';
        return { _k: newKey(), id: str(q.id), kind: q.kind, prompt: str(q.prompt), options, multiple: q.multiple === true, tfng, fillAnswers: fill, caseSensitive: q.caseSensitive === true };
      });
      return blocks && questions ? { type, blocks, questions, explanation } : null;
    }
    case 'APP_BUILDER': {
      const prompt = items(raw.prompt, parseBlock);
      const rubric = typeof raw.rubric === 'object' && raw.rubric !== null ? (raw.rubric as Record<string, unknown>) : {};
      const strings = (value: unknown): string[] => (Array.isArray(value) ? value.filter((entry): entry is string => typeof entry === 'string') : []);
      const design = typeof raw.design === 'object' && raw.design !== null && Array.isArray((raw.design as { components?: unknown }).components) ? (raw.design as Project['design']) : null;
      if (!prompt || !design || !Array.isArray(raw.blocks)) return null;
      return {
        type,
        prompt,
        project: { design, blocks: raw.blocks as Project['blocks'] },
        requiredComponents: strings(rubric.requiredComponents) as ComponentType[],
        requiredEvents: strings(rubric.requiredEvents),
        minBlocks: num(rubric.minBlocks),
        imageMediaIds: strings(raw.imageMediaIds),
        audioMediaIds: strings(raw.audioMediaIds),
        explanation,
      };
    }
    case 'CODE_TEXT': {
      const prompt = items(raw.prompt, parseBlock);
      const tests = items(raw.tests, (t): ECodeTest | null => (typeof t.id === 'string' ? { _k: newKey(), id: t.id, input: str(t.input), expected: str(t.expected), hidden: t.hidden === true } : null));
      const language = raw.language === 'JAVASCRIPT' ? 'JAVASCRIPT' : 'PYTHON';
      // Bài đã lưu thì lời giải mẫu đã qua kiểm lúc lưu; mở lên chưa sửa gì thì coi là đã kiểm (sửa mới đổi về false).
      return prompt && tests ? { type, prompt, language, starterCode: str(raw.starterCode), timeLimitSeconds: num(raw.timeLimitSeconds), tests, sampleSolution: str(raw.sampleSolution), explanation, verified: true } : null;
    }
    case 'CODE_GRID': {
      const prompt = items(raw.prompt, parseBlock);
      const rows = Array.isArray(raw.rows) ? raw.rows.filter((row): row is string => typeof row === 'string') : null;
      const allowed = Array.isArray(raw.allowedBlocks) ? ALL_BLOCKS.filter((block) => (raw.allowedBlocks as unknown[]).includes(block)) : null;
      const sample = parseProgram(raw.sampleSolution);
      return prompt && rows && rows.length > 0 && allowed && sample ? { type, prompt, rows, allowedBlocks: allowed, maxBlocks: num(raw.maxBlocks), starBlocks: num(raw.starBlocks), sampleSolution: sample, explanation } : null;
    }
  }
}

/** Cây khối của api (`GridRunner.Node`): chỉ giữ trường biết, sai hình dạng thì null (màn hình báo lỗi, không sửa nhầm). */
function parseProgram(value: unknown): ProgramNode[] | null {
  if (!Array.isArray(value)) return null;
  const out: ProgramNode[] = [];
  for (const entry of value) {
    if (!isRecord(entry) || typeof entry.id !== 'string') return null;
    const type = ALL_BLOCKS.find((block) => block === entry.type);
    if (!type) return null;
    const node: ProgramNode = { id: entry.id, type };
    if (typeof entry.times === 'number') node.times = entry.times;
    for (const key of ['body', 'then', 'else'] as const) {
      if (entry[key] !== undefined && entry[key] !== null) {
        const children = parseProgram(entry[key]);
        if (!children) return null;
        node[key] = children;
      }
    }
    out.push(node);
  }
  return out;
}

function parseTurn(entry: Record<string, unknown>): ETurn | null {
  const speaker = entry.speaker;
  if (speaker !== 'PARTNER' && speaker !== 'STUDENT') return null;
  const options = entry.options === undefined || entry.options === null ? [] : items(entry.options, (o) => ({ _k: newKey(), id: str(o.id), text: str(o.text), correct: o.correct === true }));
  return options ? { _k: newKey(), id: str(entry.id), speaker, text: str(entry.text), audioMediaId: str(entry.audioMediaId), options } : null;
}

// ── Gửi lên api ───────────────────────────────────────────────────────────────

/** Chuỗi trống thành `undefined` (JSON bỏ trường): id media và lời giải trống là "không có", không phải chuỗi rỗng. */
const orUndefined = (value: string): string | undefined => (value.trim() === '' ? undefined : value);

/** Số từ ô nhập: nhận cả dấu phẩy thập phân; không phải số hữu hạn thì `null`. */
export function parseDecimal(raw: string): number | null {
  const text = raw.trim();
  // Có cả ký hiệu mũ: số api trả về, như 1.6e-19, được `String()` đổi thành dạng đó, và editor phải đọc lại được dữ liệu của chính nó.
  if (!/^[+-]?(\d+([.,]\d*)?|[.,]\d+)([eE][+-]?\d+)?$/.test(text)) return null;
  const value = Number(text.replace(',', '.'));
  return Number.isFinite(value) ? value : null;
}

function wireBlocks(blocks: EBlock[]) {
  return blocks.map((block) => {
    switch (block.type) {
      case 'TEXT':
        return { type: block.type, markdown: block.markdown };
      case 'IMAGE':
        return { type: block.type, mediaId: block.mediaId, alt: orUndefined(block.alt) };
      case 'AUDIO':
        return { type: block.type, mediaId: block.mediaId };
      case 'VIDEO':
        return { type: block.type, url: block.url.trim() };
      case 'GRAPH':
        return {
          type: block.type,
          expressions: block.expressions.split('\n').map((line) => line.trim()).filter((line) => line !== ''),
          xMin: parseDecimal(block.xMin),
          xMax: parseDecimal(block.xMax),
          yMin: parseDecimal(block.yMin),
          yMax: parseDecimal(block.yMax),
        };
    }
  });
}

/** JSON gửi lên: bỏ `_k`, chuỗi trống thành vắng mặt, số đổi từ chuỗi. */
export function serialize(content: EContent): Record<string, unknown> {
  switch (content.type) {
    case 'CONTENT':
      return { blocks: wireBlocks(content.blocks) };
    case 'FLASHCARD':
      // id giữ nguyên khi sửa thẻ (api suy id từ mặt trước nếu để trống): học sinh gửi id này khi bấm "Ôn lại".
      return { cards: content.cards.map((c) => ({ id: orUndefined(c.id), front: c.front, back: c.back, phonetic: orUndefined(c.phonetic), example: orUndefined(c.example), imageMediaId: orUndefined(c.imageMediaId), audioMediaId: orUndefined(c.audioMediaId) })) };
    case 'MCQ':
      return {
        prompt: wireBlocks(content.prompt),
        options: content.options.map((o) => ({ id: o.id, text: o.text, correct: o.correct })),
        multiple: content.multiple,
        explanation: orUndefined(content.explanation),
      };
    case 'FILL_BLANK':
      return {
        text: content.text,
        blanks: content.blanks.map((b) => ({ answers: b.answers.map((a) => a.trim()).filter((a) => a !== ''), caseSensitive: b.caseSensitive })),
        explanation: orUndefined(content.explanation),
      };
    case 'MATCH':
      return { pairs: content.pairs.map((p) => ({ id: p.id, left: p.left, right: p.right, leftImageMediaId: orUndefined(p.leftImageMediaId) })), explanation: orUndefined(content.explanation) };
    case 'ORDER':
      return { items: content.items.map((i) => ({ id: i.id, text: i.text })), explanation: orUndefined(content.explanation) };
    case 'NUMERIC':
      return {
        prompt: wireBlocks(content.prompt),
        answer: parseDecimal(content.answer),
        tolerance: parseDecimal(content.tolerance),
        unit: orUndefined(content.unit),
        explanation: orUndefined(content.explanation),
      };
    case 'DIALOGUE':
      return {
        partnerName: content.partnerName,
        turns: content.turns.map((turn) =>
          turn.speaker === 'PARTNER'
            ? { id: turn.id, speaker: turn.speaker, text: turn.text, audioMediaId: orUndefined(turn.audioMediaId) }
            : { id: turn.id, speaker: turn.speaker, options: turn.options.map((o) => ({ id: o.id, text: o.text, correct: o.correct })) },
        ),
        explanation: orUndefined(content.explanation),
      };
    case 'WRITING':
      return { prompt: wireBlocks(content.prompt), maxWords: content.maxWords.trim() === '' ? undefined : Number(content.maxWords.trim()) };
    case 'SPEAKING':
      return {
        prompt: content.prompt.length > 0 ? wireBlocks(content.prompt) : undefined,
        sentences: content.sentences.map((s) => ({ id: s.id, text: s.text.trim(), audioMediaId: orUndefined(s.audioMediaId) })),
      };
    case 'PASSAGE':
      return {
        blocks: wireBlocks(content.blocks),
        questions: content.questions.map((q) =>
          q.kind === 'MCQ'
            ? { id: q.id, kind: q.kind, prompt: q.prompt.trim(), options: q.options.map((o) => ({ id: o.id, text: o.text, correct: o.correct })), multiple: q.multiple }
            : q.kind === 'TFNG'
              ? { id: q.id, kind: q.kind, prompt: q.prompt.trim(), answer: q.tfng }
              : { id: q.id, kind: q.kind, prompt: q.prompt.trim(), answers: fillList(q.fillAnswers), caseSensitive: q.caseSensitive },
        ),
        explanation: orUndefined(content.explanation),
      };
    case 'APP_BUILDER':
      return {
        prompt: wireBlocks(content.prompt),
        design: content.project.design,
        blocks: content.project.blocks,
        rubric: { requiredComponents: content.requiredComponents, requiredEvents: content.requiredEvents, minBlocks: Number(content.minBlocks.trim() || '0') },
        imageMediaIds: content.imageMediaIds.filter((id) => id !== ''),
        audioMediaIds: content.audioMediaIds.filter((id) => id !== ''),
        explanation: orUndefined(content.explanation),
      };
    case 'CODE_TEXT':
      return {
        prompt: wireBlocks(content.prompt),
        language: content.language,
        starterCode: content.starterCode,
        timeLimitSeconds: Number(content.timeLimitSeconds.trim()),
        tests: content.tests.map((test) => ({ id: test.id, input: test.input, expected: test.expected, hidden: test.hidden })),
        sampleSolution: content.sampleSolution,
        explanation: orUndefined(content.explanation),
      };
    case 'CODE_GRID':
      return {
        prompt: wireBlocks(content.prompt),
        rows: content.rows,
        allowedBlocks: content.allowedBlocks,
        maxBlocks: Number(content.maxBlocks.trim()),
        starBlocks: Number(content.starBlocks.trim()),
        sampleSolution: content.sampleSolution,
        explanation: orUndefined(content.explanation),
      };
  }
}

/** Props chung của editor từng loại: nhận nội dung của đúng loại đó và trả nội dung mới. */
export type EditorProps<K extends EContent['type']> = {
  content: Extract<EContent, { type: K }>;
  onChange: (content: Extract<EContent, { type: K }>) => void;
};

/** Mọi khối của nội dung (đề bài hoặc trang), để kiểm tra chung trước khi gửi. */
export function blocksOf(content: EContent): EBlock[] {
  switch (content.type) {
    case 'CONTENT':
    case 'PASSAGE':
      return content.blocks;
    case 'MCQ':
    case 'NUMERIC':
    case 'WRITING':
    case 'SPEAKING':
    case 'CODE_GRID':
    case 'CODE_TEXT':
    case 'APP_BUILDER':
      return content.prompt;
    default:
      return [];
  }
}

/** Khối đồ thị có khoảng không phải số, hoặc không có biểu thức nào: báo ngay ở trình duyệt thay vì lỗi chung của api. */
export function hasInvalidGraph(content: EContent): boolean {
  return blocksOf(content).some(
    (block) =>
      block.type === 'GRAPH' &&
      (block.expressions.trim() === '' || [block.xMin, block.xMax, block.yMin, block.yMax].some((value) => parseDecimal(value) === null)),
  );
}

/**
 * Lỗi của hội thoại, nói theo SỐ THỨ TỰ lượt (lỗi của api nói theo id lượt, là chuỗi ngẫu nhiên giáo viên không thấy). Cùng luật
 * với `ActivityCodec.checkDialogue`; api vẫn kiểm tra lại.
 */
export type DialogueProblem =
  | { code: 'partnerName' }
  | { code: 'noStudentTurn' }
  | { code: 'partnerText' | 'optionEmpty' | 'optionDuplicate' | 'optionCount' | 'twoStudentTurns'; turn: number };

export function dialogueProblem(content: Extract<EContent, { type: 'DIALOGUE' }>): DialogueProblem | null {
  if (content.partnerName.trim() === '') return { code: 'partnerName' };
  let previousStudent = false;
  for (const [index, turn] of content.turns.entries()) {
    const n = index + 1;
    if (turn.speaker === 'PARTNER') {
      if (turn.text.trim() === '') return { code: 'partnerText', turn: n };
      previousStudent = false;
      continue;
    }
    if (previousStudent) return { code: 'twoStudentTurns', turn: n };
    previousStudent = true;
    if (turn.options.length < 2 || turn.options.length > DIALOGUE_MAX_OPTIONS) return { code: 'optionCount', turn: n };
    if (turn.options.some((option) => option.text.trim() === '')) return { code: 'optionEmpty', turn: n };
    // Api so trùng theo NFKC, bỏ hoa thường và khoảng trắng thừa.
    const keys = turn.options.map((option) => option.text.normalize('NFKC').trim().replace(/\s+/g, ' ').toLowerCase());
    if (new Set(keys).size !== keys.length) return { code: 'optionDuplicate', turn: n };
  }
  return content.turns.some((turn) => turn.speaker === 'STUDENT') ? null : { code: 'noStudentTurn' };
}

/** Số từ tối đa của bài viết: trống (không giới hạn) hoặc số nguyên 1–2000 như api. */
export function maxWordsValid(raw: string): boolean {
  const text = raw.trim();
  if (text === '') return true;
  if (!/^\d+$/.test(text)) return false;
  const value = Number(text);
  return value >= 1 && value <= WRITING_MAX_WORDS;
}

/**
 * Bài chưa điền đủ: báo ngay ở trình duyệt bằng câu dễ hiểu, thay vì để api từ chối bằng lỗi kỹ thuật ("blanks[0].answers must not be
 * empty"). Cùng luật với `ActivityCodec` và Bean Validation ở api (api vẫn kiểm tra lại); đổi luật ở đó thì sửa cả hàm này.
 * Trả mã lỗi và số thứ tự (từ 1) của mục sai, nếu có.
 */
export type IncompleteProblem = { code: 'blockText' | 'mcqOptionEmpty' | 'mcqNoCorrect' | 'mcqOneCorrect' | 'mcqDuplicate' | 'fillText' | 'fillAnswer' | 'matchEmpty' | 'matchDuplicate' | 'orderEmpty' | 'flashcardEmpty' | 'speakingEmpty' | 'speakingCount' | 'gridRows' | 'gridAllowed' | 'gridMax' | 'gridStars' | 'gridSampleEmpty' | 'gridSampleBlocks' | 'gridSampleLimit' | 'gridUnsolvable' | 'passageCount' | 'passagePrompt' | 'passageOption' | 'passageNoCorrect' | 'passageOneCorrect' | 'passageDuplicate' | 'passageFill' | 'codeTime' | 'codeTests' | 'codeNoVisible' | 'codeExpected' | 'codeSize' | 'codeSampleEmpty' | 'codeUnverified' | 'appErrors' | 'appMinBlocks' | 'appMedia' | 'appEmptyDesign'; n?: number };

const blank = (text: string): boolean => text.trim() === '';
/** Khoá so trùng như api: NFKC, bỏ hoa thường và khoảng trắng thừa. */
const sameKey = (text: string): string => text.normalize('NFKC').trim().replace(/\s+/g, ' ').toLowerCase();

export function incompleteProblem(content: EContent): IncompleteProblem | null {
  if (blocksOf(content).some((block) => block.type === 'TEXT' && blank(block.markdown))) return { code: 'blockText' };
  switch (content.type) {
    case 'MCQ': {
      const empty = content.options.findIndex((option) => blank(option.text));
      if (empty >= 0) return { code: 'mcqOptionEmpty', n: empty + 1 };
      const keys = content.options.map((option) => sameKey(option.text));
      if (new Set(keys).size !== keys.length) return { code: 'mcqDuplicate' };
      const correct = content.options.filter((option) => option.correct).length;
      if (correct === 0) return { code: 'mcqNoCorrect' };
      if (!content.multiple && correct !== 1) return { code: 'mcqOneCorrect' };
      return null;
    }
    case 'FILL_BLANK': {
      // Chỗ trống trong câu phải là {{1}} đến {{n}}, mỗi số đúng một lần, khớp số ô đáp án.
      const found = [...content.text.matchAll(/\{\{(\d+)\}\}/g)].map((match) => Number(match[1]));
      const expected = content.blanks.map((_, index) => index + 1);
      if (found.length !== expected.length || !expected.every((n) => found.includes(n))) return { code: 'fillText' };
      const missing = content.blanks.findIndex((entry) => entry.answers.every((answer) => blank(answer)));
      return missing >= 0 ? { code: 'fillAnswer', n: missing + 1 } : null;
    }
    case 'MATCH': {
      const empty = content.pairs.findIndex((pair) => blank(pair.left) || blank(pair.right));
      if (empty >= 0) return { code: 'matchEmpty', n: empty + 1 };
      const rights = content.pairs.map((pair) => sameKey(pair.right));
      return new Set(rights).size === rights.length ? null : { code: 'matchDuplicate' };
    }
    case 'ORDER': {
      const empty = content.items.findIndex((item) => blank(item.text));
      return empty >= 0 ? { code: 'orderEmpty', n: empty + 1 } : null;
    }
    case 'FLASHCARD': {
      const empty = content.cards.findIndex((card) => blank(card.front) || blank(card.back));
      return empty >= 0 ? { code: 'flashcardEmpty', n: empty + 1 } : null;
    }
    case 'SPEAKING': {
      if (content.sentences.length < 1 || content.sentences.length > SPEAKING_MAX_SENTENCES) return { code: 'speakingCount' };
      const empty = content.sentences.findIndex((sentence) => blank(sentence.text));
      return empty >= 0 ? { code: 'speakingEmpty', n: empty + 1 } : null;
    }
    case 'CODE_GRID':
      return codeGridProblem(content);
    case 'CODE_TEXT':
      return codeTextProblem(content);
    case 'APP_BUILDER':
      return appBuilderProblem(content);
    case 'PASSAGE':
      return passageProblem(content);
    default:
      return null;
  }
}

/** Mỗi dòng một đáp án chấp nhận được; bỏ dòng trống và khoảng trắng hai đầu (như `ActivityCodec.checkPassage`). */
const fillList = (text: string): string[] => text.split('\n').map((line) => line.trim()).filter((line) => line !== '');

/** Cùng luật với `ActivityCodec.checkPassage` (api vẫn kiểm tra lại): số câu con, đề của từng câu, đáp án đủ và không trùng. n là số thứ tự (từ 1) của câu con sai. */
function passageProblem(content: Extract<EContent, { type: 'PASSAGE' }>): IncompleteProblem | null {
  if (content.questions.length < 1 || content.questions.length > PASSAGE_MAX_QUESTIONS) return { code: 'passageCount' };
  for (const [index, q] of content.questions.entries()) {
    const n = index + 1;
    if (blank(q.prompt)) return { code: 'passagePrompt', n };
    if (q.kind === 'FILL' && fillList(q.fillAnswers).length === 0) return { code: 'passageFill', n };
    if (q.kind !== 'MCQ') continue;
    if (q.options.length < 2 || q.options.length > PASSAGE_MAX_OPTIONS || q.options.some((o) => blank(o.text))) return { code: 'passageOption', n };
    const keys = q.options.map((o) => sameKey(o.text));
    if (new Set(keys).size !== keys.length) return { code: 'passageDuplicate', n };
    const correct = q.options.filter((o) => o.correct).length;
    if (correct === 0) return { code: 'passageNoCorrect', n };
    if (!q.multiple && correct !== 1) return { code: 'passageOneCorrect', n };
  }
  return null;
}

/** Lưới hợp lệ như `GridPrograms.checkRows`: 1 đến 8 hàng, 1 đến 10 cột, hàng đều nhau, ký tự hợp lệ, đúng một ô xuất phát và một đích. */
export function validGrid(rows: readonly string[]): boolean {
  if (rows.length < 1 || rows.length > GRID_MAX_HEIGHT || rows[0].length < 1 || rows[0].length > GRID_MAX_WIDTH) return false;
  const cells = rows.join('');
  return rows.every((row) => row.length === rows[0].length) && /^[.=~BTo*^>v<]*$/.test(cells) && [...cells].filter((c) => '^>v<'.includes(c)).length === 1 && [...cells].filter((c) => c === '*').length === 1;
}

/** Các loại khối trong cây chương trình (kể cả lồng). */
function typesIn(program: readonly ProgramNode[]): Set<BlockType> {
  const out = new Set<BlockType>();
  for (const node of program) {
    out.add(node.type);
    for (const type of [...typesIn(node.body ?? []), ...typesIn(node.then ?? []), ...typesIn(node.else ?? [])]) out.add(type);
  }
  return out;
}

/** Cùng luật với `ActivityCodec.checkAppBuilder` (api vẫn kiểm tra lại): rubric hợp lệ, dự án mẫu không có lỗi khối và chỉ dùng media của bài. */
function appBuilderProblem(content: Extract<EContent, { type: 'APP_BUILDER' }>): IncompleteProblem | null {
  if (!/^\d{1,3}$/.test(content.minBlocks.trim() || '0') || Number(content.minBlocks.trim() || '0') > 500) return { code: 'appMinBlocks' };
  const components = content.project.design.components;
  const images = new Set(content.imageMediaIds);
  const audios = new Set(content.audioMediaIds);
  const outside = components.some((component) => (typeof component.props.Picture === 'string' && component.props.Picture !== '' && !images.has(component.props.Picture)) || (typeof component.props.Source === 'string' && component.props.Source !== '' && !audios.has(component.props.Source)));
  if (outside) return { code: 'appMedia' };
  return checkBlocks(content.project).errors > 0 ? { code: 'appErrors' } : null;
}

/** Cùng luật với `ActivityCodec.checkCodeText` (api vẫn kiểm tra lại), cộng việc chỉ lưu khi lời giải mẫu đã chạy đúng hết bộ test ở trình duyệt. */
function codeTextProblem(content: Extract<EContent, { type: 'CODE_TEXT' }>): IncompleteProblem | null {
  const seconds = /^\d+$/.test(content.timeLimitSeconds.trim()) ? Number(content.timeLimitSeconds.trim()) : NaN;
  if (!(seconds >= 1 && seconds <= 10)) return { code: 'codeTime' };
  if (content.tests.length < 1 || content.tests.length > CODE_TESTS_MAX) return { code: 'codeTests' };
  if (content.tests.every((test) => test.hidden)) return { code: 'codeNoVisible' };
  const empty = content.tests.findIndex((test) => blank(test.expected));
  if (empty >= 0) return { code: 'codeExpected', n: empty + 1 };
  const total = content.starterCode.length + content.sampleSolution.length + content.explanation.length + content.tests.reduce((sum, test) => sum + test.input.length + test.expected.length, 0);
  if (content.tests.some((test) => test.input.length > CODE_IO_MAX || test.expected.length > CODE_IO_MAX) || content.starterCode.length > CODE_MAX || content.sampleSolution.length > CODE_MAX || total > CODE_TOTAL_MAX) return { code: 'codeSize' };
  if (blank(content.sampleSolution)) return { code: 'codeSampleEmpty' };
  return content.verified ? null : { code: 'codeUnverified' };
}

/** Cùng luật với `ActivityCodec.checkCodeGrid` (api vẫn kiểm tra lại): lưới, khối, hai mốc, và lời giải mẫu phải giải được bài. */
function codeGridProblem(content: Extract<EContent, { type: 'CODE_GRID' }>): IncompleteProblem | null {
  if (!validGrid(content.rows)) return { code: 'gridRows' };
  if (content.allowedBlocks.length === 0) return { code: 'gridAllowed' };
  const max = /^\d+$/.test(content.maxBlocks.trim()) ? Number(content.maxBlocks.trim()) : NaN;
  const stars = /^\d+$/.test(content.starBlocks.trim()) ? Number(content.starBlocks.trim()) : NaN;
  if (!(max >= 1 && max <= GRID_MAX_BLOCKS)) return { code: 'gridMax' };
  if (!(stars >= 1 && stars <= max)) return { code: 'gridStars' };
  if (content.sampleSolution.length === 0) return { code: 'gridSampleEmpty' };
  if ([...typesIn(content.sampleSolution)].some((type) => !content.allowedBlocks.includes(type))) return { code: 'gridSampleBlocks' };
  if (countBlocks(content.sampleSolution) > max) return { code: 'gridSampleLimit' };
  const run = runGrid(content.rows, stars, content.sampleSolution).result;
  return run.reached && run.coins >= countCoins(content.rows) ? null : { code: 'gridUnsolvable' };
}

````

## `model.ts (Xưởng App)`

`web/src/features/workshop/model.ts`

````ts
/**
 * Mô hình dự án Xưởng App (B28, U20). Hình dạng JSON GIỐNG HỆT `AppProjects.java` ở api (api kiểm chặt và chuẩn hoá lại; đổi luật ở đó thì sửa cả đây):
 * `design` là danh sách phẳng thành phần (thứ tự là thứ tự hiện, `parent` là khối xếp ngang hay dọc chứa nó), `blocks` là các khối cấp cao (`declare` biến toàn cục và
 * `event` trình xử lý) với cây lệnh bên trong. Không có khối gọi mạng hay chạy mã.
 */
export type ComponentType = 'Button' | 'Label' | 'Image' | 'TextBox' | 'HorizontalArrangement' | 'VerticalArrangement' | 'Sound' | 'Timer' | 'ShakeSensor';
export type PropValue = string | number | boolean;
export type PropKind = 'text' | 'bool' | 'int' | 'color' | 'image' | 'audio';

export type PropDef = { name: string; kind: PropKind; min?: number; max?: number; writable: boolean; initial: PropValue };

export type ComponentDef = { props: PropDef[]; container: boolean; hidden: boolean; events: string[]; methods: string[] };

const prop = (name: string, kind: PropKind, initial: PropValue, writable = true, min?: number, max?: number): PropDef => ({ name, kind, initial, writable, min, max });

/** Bảng thành phần, thuộc tính (kiểu, khoảng), sự kiện và phương thức. Trùng `AppProjects.PROPS`, `EVENTS`, `METHODS`. */
export const COMPONENT_DEFS: Record<ComponentType, ComponentDef> = {
  Button: { props: [prop('Text', 'text', 'Nút'), prop('Enabled', 'bool', true), prop('BackgroundColor', 'color', '#2563eb')], container: false, hidden: false, events: ['Click'], methods: [] },
  Label: { props: [prop('Text', 'text', 'Nhãn'), prop('FontSize', 'int', 18, true, 8, 48), prop('TextColor', 'color', '#111827')], container: false, hidden: false, events: [], methods: [] },
  Image: { props: [prop('Picture', 'image', ''), prop('Width', 'int', 120, false, 10, 400), prop('Height', 'int', 120, false, 10, 400)], container: false, hidden: false, events: [], methods: [] },
  TextBox: { props: [prop('Text', 'text', ''), prop('Hint', 'text', 'Gõ vào đây', true, 0, 100)], container: false, hidden: false, events: ['TextChanged'], methods: [] },
  HorizontalArrangement: { props: [], container: true, hidden: false, events: [], methods: [] },
  VerticalArrangement: { props: [], container: true, hidden: false, events: [], methods: [] },
  Sound: { props: [prop('Source', 'audio', '')], container: false, hidden: true, events: [], methods: ['Play', 'Stop'] },
  Timer: { props: [prop('Interval', 'int', 1000, true, 100, 60_000), prop('Enabled', 'bool', true)], container: false, hidden: true, events: ['Tick'], methods: [] },
  ShakeSensor: { props: [prop('Enabled', 'bool', true)], container: false, hidden: true, events: ['Shaking'], methods: [] },
};
export const COMPONENT_TYPES = Object.keys(COMPONENT_DEFS) as ComponentType[];
export const SCREEN = 'Screen1';

export type Component = { id: string; type: ComponentType; parent: string | null; props: Record<string, PropValue> };
export type Design = { components: Component[] };

export type Expr =
  | { type: 'num'; value: number }
  | { type: 'text'; value: string }
  | { type: 'bool'; value: boolean }
  | { type: 'get_prop'; component: string; prop: string }
  | { type: 'get_var'; name: string }
  | { type: 'math'; op: '+' | '-' | '*' | '/' | '%'; a: Expr; b: Expr }
  | { type: 'compare'; op: '==' | '!=' | '<' | '<=' | '>' | '>='; a: Expr; b: Expr }
  | { type: 'logic'; op: 'and' | 'or'; a: Expr; b: Expr }
  | { type: 'not'; a: Expr }
  | { type: 'text_length'; a: Expr }
  | { type: 'list_length'; a: Expr }
  | { type: 'join'; parts: Expr[] }
  | { type: 'random_int'; from: Expr; to: Expr }
  | { type: 'list_create'; items: Expr[] }
  | { type: 'list_get'; name: string; index: Expr };

export type Stmt =
  | { type: 'set_prop'; component: string; prop: string; value: Expr }
  | { type: 'call'; component: string; method: string }
  | { type: 'if'; cond: Expr; then: Stmt[]; else: Stmt[] }
  | { type: 'repeat'; times: Expr; body: Stmt[] }
  | { type: 'while'; cond: Expr; body: Stmt[] }
  | { type: 'set_var'; name: string; value: Expr }
  | { type: 'list_add'; name: string; item: Expr };

export type TopBlock = { type: 'declare'; name: string; value: Expr } | { type: 'event'; component: string; event: string; body: Stmt[] };
export type Project = { design: Design; blocks: TopBlock[] };

export const EMPTY_PROJECT: Project = { design: { components: [] }, blocks: [] };

/** Loại của thành phần (hoặc `Screen` cho Screen1); null nếu không có. */
export function typeOf(design: Design, id: string): ComponentType | 'Screen' | null {
  if (id === SCREEN) return 'Screen';
  return design.components.find((component) => component.id === id)?.type ?? null;
}

export function eventsFor(type: ComponentType | 'Screen'): string[] {
  return type === 'Screen' ? ['Initialize'] : COMPONENT_DEFS[type].events;
}

/** Mọi cặp (thành phần, sự kiện) có thể có trình xử lý. */
export function eventTargets(design: Design): { component: string; event: string }[] {
  const out = [{ component: SCREEN, event: 'Initialize' }];
  for (const component of design.components) for (const event of COMPONENT_DEFS[component.type].events) out.push({ component: component.id, event });
  return out;
}

export function initialProps(type: ComponentType): Record<string, PropValue> {
  return Object.fromEntries(COMPONENT_DEFS[type].props.map((def) => [def.name, def.initial]).filter(([, value]) => value !== ''));
}

/** Tên mới theo kiểu App Inventor: Button1, Button2... không trùng tên nào. */
export function newId(design: Design, type: ComponentType): string {
  const taken = new Set(design.components.map((component) => component.id));
  for (let n = 1; ; n++) if (!taken.has(`${type}${n}`)) return `${type}${n}`;
}

export const MAX_COMPONENTS = 100;
export const MAX_BLOCKS = 500;

/** Thêm một thành phần vào `parent` (null là màn hình); thành phần ẩn luôn ở gốc. Trả dự án mới và id thành phần mới (null nếu đầy). */
export function addComponent(project: Project, type: ComponentType, parent: string | null): { project: Project; id: string | null } {
  if (project.design.components.length >= MAX_COMPONENTS) return { project, id: null };
  const id = newId(project.design, type);
  const inside = parent !== null && !COMPONENT_DEFS[type].hidden && project.design.components.some((c) => c.id === parent && COMPONENT_DEFS[c.type].container);
  const component: Component = { id, type, parent: inside ? parent : null, props: initialProps(type) };
  // Thành phần con đặt ngay sau thành phần cha và các con của nó, để thứ tự phẳng vẫn "cha trước con".
  const components = [...project.design.components];
  if (inside) {
    let last = components.findIndex((c) => c.id === parent);
    for (let i = last + 1; i < components.length; i++) if (isInside(components, components[i].id, parent as string)) last = i;
    components.splice(last + 1, 0, component);
  } else {
    components.push(component);
  }
  return { project: { ...project, design: { components } }, id };
}

function isInside(components: Component[], id: string, ancestor: string): boolean {
  const byId = new Map(components.map((c) => [c.id, c]));
  for (let at = byId.get(id)?.parent; at; at = byId.get(at)?.parent) if (at === ancestor) return true;
  return false;
}

/** Xoá thành phần cùng các con và mọi khối nhắc tới chúng (trình xử lý của chúng, lệnh đặt hay gọi chúng, khối đọc thuộc tính của chúng). */
export function removeComponent(project: Project, id: string): Project {
  const gone = new Set(project.design.components.filter((c) => c.id === id || isInside(project.design.components, c.id, id)).map((c) => c.id));
  const components = project.design.components.filter((c) => !gone.has(c.id));
  const blocks: TopBlock[] = [];
  for (const block of project.blocks) {
    if (block.type === 'event') {
      if (gone.has(block.component)) continue;
      blocks.push({ ...block, body: scrubStmts(block.body, gone) });
    } else {
      blocks.push({ ...block, value: refsGone(block.value, gone) ? { type: 'num', value: 0 } : block.value });
    }
  }
  return { design: { components }, blocks };
}

function refsGone(expr: Expr, gone: Set<string>): boolean {
  switch (expr.type) {
    case 'get_prop':
      return gone.has(expr.component);
    case 'math':
    case 'compare':
    case 'logic':
      return refsGone(expr.a, gone) || refsGone(expr.b, gone);
    case 'not':
    case 'text_length':
    case 'list_length':
      return refsGone(expr.a, gone);
    case 'join':
      return expr.parts.some((part) => refsGone(part, gone));
    case 'random_int':
      return refsGone(expr.from, gone) || refsGone(expr.to, gone);
    case 'list_create':
      return expr.items.some((item) => refsGone(item, gone));
    case 'list_get':
      return refsGone(expr.index, gone);
    default:
      return false;
  }
}

function scrubStmts(list: Stmt[], gone: Set<string>): Stmt[] {
  const out: Stmt[] = [];
  for (const stmt of list) {
    switch (stmt.type) {
      case 'set_prop':
        if (!gone.has(stmt.component) && !refsGone(stmt.value, gone)) out.push(stmt);
        break;
      case 'call':
        if (!gone.has(stmt.component)) out.push(stmt);
        break;
      case 'if':
        if (!refsGone(stmt.cond, gone)) out.push({ ...stmt, then: scrubStmts(stmt.then, gone), else: scrubStmts(stmt.else, gone) });
        break;
      case 'repeat':
        if (!refsGone(stmt.times, gone)) out.push({ ...stmt, body: scrubStmts(stmt.body, gone) });
        break;
      case 'while':
        if (!refsGone(stmt.cond, gone)) out.push({ ...stmt, body: scrubStmts(stmt.body, gone) });
        break;
      case 'set_var':
        if (!refsGone(stmt.value, gone)) out.push(stmt);
        break;
      case 'list_add':
        if (!refsGone(stmt.item, gone)) out.push(stmt);
        break;
    }
  }
  return out;
}

/** Đổi tên thành phần và mọi chỗ khối nhắc tới nó. Trả null nếu tên mới không hợp lệ hay đã có. */
export function renameComponent(project: Project, from: string, to: string): Project | null {
  if (!/^[A-Za-z][A-Za-z0-9]{0,24}$/.test(to) || to === SCREEN || project.design.components.some((c) => c.id === to)) return null;
  const swap = (name: string) => (name === from ? to : name);
  const expr = (e: Expr): Expr => {
    switch (e.type) {
      case 'get_prop':
        return { ...e, component: swap(e.component) };
      case 'math':
      case 'compare':
      case 'logic':
        return { ...e, a: expr(e.a), b: expr(e.b) };
      case 'not':
      case 'text_length':
      case 'list_length':
        return { ...e, a: expr(e.a) };
      case 'join':
        return { ...e, parts: e.parts.map(expr) };
      case 'random_int':
        return { ...e, from: expr(e.from), to: expr(e.to) };
      case 'list_create':
        return { ...e, items: e.items.map(expr) };
      case 'list_get':
        return { ...e, index: expr(e.index) };
      default:
        return e;
    }
  };
  const stmts = (list: Stmt[]): Stmt[] =>
    list.map((s): Stmt => {
      switch (s.type) {
        case 'set_prop':
          return { ...s, component: swap(s.component), value: expr(s.value) };
        case 'call':
          return { ...s, component: swap(s.component) };
        case 'if':
          return { ...s, cond: expr(s.cond), then: stmts(s.then), else: stmts(s.else) };
        case 'repeat':
          return { ...s, times: expr(s.times), body: stmts(s.body) };
        case 'while':
          return { ...s, cond: expr(s.cond), body: stmts(s.body) };
        case 'set_var':
          return { ...s, value: expr(s.value) };
        case 'list_add':
          return { ...s, item: expr(s.item) };
      }
    });
  return {
    design: { components: project.design.components.map((c) => ({ ...c, id: swap(c.id), parent: c.parent === null ? null : swap(c.parent) })) },
    blocks: project.blocks.map((b): TopBlock => (b.type === 'event' ? { ...b, component: swap(b.component), body: stmts(b.body) } : { ...b, value: expr(b.value) })),
  };
}

/** Số khối của dự án, đếm như api (`AppProjects.blockCount`): mọi khối, kể cả khối giá trị. */
export function countBlocks(blocks: TopBlock[]): number {
  const expr = (e: Expr): number => {
    switch (e.type) {
      case 'math':
      case 'compare':
      case 'logic':
        return 1 + expr(e.a) + expr(e.b);
      case 'not':
      case 'text_length':
      case 'list_length':
        return 1 + expr(e.a);
      case 'join':
        return 1 + e.parts.reduce((sum, part) => sum + expr(part), 0);
      case 'random_int':
        return 1 + expr(e.from) + expr(e.to);
      case 'list_create':
        return 1 + e.items.reduce((sum, item) => sum + expr(item), 0);
      case 'list_get':
        return 1 + expr(e.index);
      default:
        return 1;
    }
  };
  const stmts = (list: Stmt[]): number =>
    list.reduce((sum, s) => {
      switch (s.type) {
        case 'set_prop':
          return sum + 1 + expr(s.value);
        case 'call':
          return sum + 1;
        case 'if':
          return sum + 1 + expr(s.cond) + stmts(s.then) + stmts(s.else);
        case 'repeat':
          return sum + 1 + expr(s.times) + stmts(s.body);
        case 'while':
          return sum + 1 + expr(s.cond) + stmts(s.body);
        case 'set_var':
          return sum + 1 + expr(s.value);
        case 'list_add':
          return sum + 1 + expr(s.item);
      }
    }, 0);
  return blocks.reduce((sum, b) => sum + (b.type === 'declare' ? 1 + expr(b.value) : 1 + stmts(b.body)), 0);
}

/** Kết quả kiểm khối, hiện dạng "0 lỗi · 1 cảnh báo" (Figma V2-17). Lỗi: khối nhắc tới thứ không còn. Cảnh báo: trình xử lý trống, thành phần không dùng. */
export type BlockCheck = { errors: number; warnings: number };

export function checkBlocks(project: Project): BlockCheck {
  const ids = new Set(project.design.components.map((c) => c.id));
  ids.add(SCREEN);
  const declared = project.blocks.filter((b) => b.type === 'declare').map((b) => (b as { name: string }).name);
  const vars = new Set(declared);
  let errors = 0;
  let warnings = 0;
  /** Thuộc tính có thật (và ghi được nếu `write`) ở thành phần: chặn khối trỏ vào thuộc tính rỗng hay không thuộc loại thành phần đó (api từ chối khi lưu). */
  const propOk = (component: string, prop: string, write: boolean): boolean => {
    const type = typeOf(project.design, component);
    if (!type || type === 'Screen') return false;
    const def = COMPONENT_DEFS[type].props.find((p) => p.name === prop);
    return !!def && (!write || def.writable);
  };
  const expr = (e: Expr) => {
    switch (e.type) {
      case 'get_prop':
        if (!propOk(e.component, e.prop, false)) errors++;
        break;
      case 'get_var':
        if (!vars.has(e.name)) errors++;
        break;
      case 'math':
      case 'compare':
      case 'logic':
        expr(e.a);
        expr(e.b);
        break;
      case 'not':
      case 'text_length':
      case 'list_length':
        expr(e.a);
        break;
      case 'join':
        e.parts.forEach(expr);
        break;
      case 'random_int':
        expr(e.from);
        expr(e.to);
        break;
      case 'list_create':
        e.items.forEach(expr);
        break;
      case 'list_get':
        if (!vars.has(e.name)) errors++;
        expr(e.index);
        break;
    }
  };
  const stmts = (list: Stmt[]) => {
    for (const s of list) {
      switch (s.type) {
        case 'set_prop':
          if (!propOk(s.component, s.prop, true)) errors++;
          expr(s.value);
          break;
        case 'call': {
          const type = typeOf(project.design, s.component);
          if (!type || type === 'Screen' || !COMPONENT_DEFS[type].methods.includes(s.method)) errors++;
          break;
        }
        case 'if':
          expr(s.cond);
          stmts(s.then);
          stmts(s.else);
          break;
        case 'repeat':
          expr(s.times);
          stmts(s.body);
          break;
        case 'while':
          expr(s.cond);
          stmts(s.body);
          break;
        case 'set_var':
        case 'list_add':
          if (!vars.has(s.name)) errors++;
          expr(s.type === 'set_var' ? s.value : s.item);
          break;
      }
    }
  };
  const handled = new Set<string>();
  const seen = new Set<string>();
  // Hai biến cùng tên: api từ chối khi lưu.
  errors += declared.length - vars.size;
  for (const block of project.blocks) {
    if (block.type === 'declare') {
      expr(block.value);
    } else {
      // Hai trình xử lý cho cùng một sự kiện: api từ chối khi lưu.
      if (seen.has(`${block.component}.${block.event}`)) errors++;
      seen.add(`${block.component}.${block.event}`);
      const handlerType = typeOf(project.design, block.component);
      if (!handlerType || !eventsFor(handlerType).includes(block.event)) errors++;
      if (block.body.length === 0) warnings++;
      handled.add(block.component);
      stmts(block.body);
    }
  }
  // Nút và hẹn giờ không có trình xử lý nào là thành phần "chết".
  for (const c of project.design.components) if ((c.type === 'Button' || c.type === 'Timer' || c.type === 'ShakeSensor') && !handled.has(c.id)) warnings++;
  return { errors, warnings };
}

/** Phần tử một thành phần theo id. */
export function find(design: Design, id: string): Component | undefined {
  return design.components.find((component) => component.id === id);
}

/** Con trực tiếp của `parent` (null là gốc), theo thứ tự hiện. */
export function childrenOf(design: Design, parent: string | null): Component[] {
  return design.components.filter((component) => component.parent === parent);
}

/** Dời thành phần (cùng các con của nó) lên (-1) hay xuống (+1) giữa các thành phần cùng cha. */
export function moveComponent(project: Project, id: string, delta: -1 | 1): Project {
  const components = project.design.components;
  const subtree = (rootId: string) => components.filter((c) => c.id === rootId || isInside(components, c.id, rootId));
  const me = components.find((c) => c.id === id);
  if (!me) return project;
  const siblings = components.filter((c) => c.parent === me.parent && COMPONENT_DEFS[c.type].hidden === COMPONENT_DEFS[me.type].hidden);
  const index = siblings.findIndex((c) => c.id === id);
  const other = siblings[index + delta];
  if (!other) return project;
  const mine = subtree(id);
  const theirs = subtree(other.id);
  const first = delta < 0 ? theirs : mine;
  const second = delta < 0 ? mine : theirs;
  const start = components.indexOf(first[0]);
  const moved = [...second, ...first];
  const rest = components.filter((c) => !first.includes(c) && !second.includes(c));
  rest.splice(start, 0, ...moved);
  return { ...project, design: { components: rest } };
}

````

