import com.moovpark.moovapp.content.JrInspector;
import java.nio.file.Files;
import java.nio.file.Path;

/** Chạy JrInspector THẬT của api trên các file project "moov-jr v1" (do run-check.cjs xuất ra). In facts; thoát 1 nếu bị từ chối. */
public class JrInspectMain {
    public static void main(String[] args) throws Exception {
        int bad = 0;
        for (String a : args) {
            try {
                System.out.println(a + " -> OK " + JrInspector.inspect(Files.readAllBytes(Path.of(a))));
            } catch (JrInspector.Invalid e) {
                bad++;
                System.out.println(a + " -> TỪ CHỐI (" + e.reason() + "): " + e.getMessage());
            }
        }
        System.exit(bad == 0 ? 0 : 1);
    }
}
