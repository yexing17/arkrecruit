import com.arkrecruit.vision.ChipDetector;
import java.util.*;

/** Kotlin 移植版驱动，输出格式与 RefGeomDump 一致 */
public class KtGeomDump {
    public static void main(String[] a) {
        Scanner sc = new Scanner(System.in, "UTF-8");
        while (sc.hasNextLine()) {
            String line = sc.nextLine().trim();
            // 空行 = 空矩形集，照常驱动
            List<ChipDetector.IntRect> boxes = new ArrayList<>();
            for (String part : line.split(";")) {
                if (part.isEmpty()) continue;
                String[] n = part.split(",");
                boxes.add(new ChipDetector.IntRect(
                    Integer.parseInt(n[0]), Integer.parseInt(n[1]),
                    Integer.parseInt(n[2]), Integer.parseInt(n[3])));
            }
            List<ChipDetector.IntRect> group = ChipDetector.INSTANCE.pickTagGroup(boxes, 8);
            StringBuilder sb = new StringBuilder("G:");
            for (ChipDetector.IntRect r : group) sb.append(fmt(r)).append(";");
            sb.append(" | C:");
            for (ChipDetector.IntRect r : group) {
                ChipDetector.IntRect crop = ChipDetector.INSTANCE.safeCropRect(r, boxes);
                sb.append(fmt(crop)).append(";");
            }
            System.out.println(sb);
        }
    }
    static String fmt(ChipDetector.IntRect r) {
        return "R(" + r.getLeft() + "," + r.getTop() + "," + r.getRight() + "," + r.getBottom() + ")";
    }
}
