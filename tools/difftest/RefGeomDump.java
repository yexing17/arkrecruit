import java.util.*;

/** oracle 驱动：stdin 矩形集 → pickTagGroup / safeCropRect 输出 */
public class RefGeomDump {
    public static void main(String[] a) {
        Scanner sc = new Scanner(System.in, "UTF-8");
        while (sc.hasNextLine()) {
            String line = sc.nextLine().trim();
            // 空行 = 空矩形集，照常驱动
            List<ReferenceGeometry.Rect> boxes = new ArrayList<>();
            for (String part : line.split(";")) {
                if (part.isEmpty()) continue;
                String[] n = part.split(",");
                boxes.add(new ReferenceGeometry.Rect(
                    Integer.parseInt(n[0]), Integer.parseInt(n[1]),
                    Integer.parseInt(n[2]), Integer.parseInt(n[3])));
            }
            List<ReferenceGeometry.Rect> group = ReferenceGeometry.pickTagGroup(boxes);
            StringBuilder sb = new StringBuilder("G:");
            for (ReferenceGeometry.Rect r : group) sb.append(r).append(";");
            // safeCropRect 对每个组成员计算
            sb.append(" | C:");
            for (ReferenceGeometry.Rect r : group) {
                ReferenceGeometry.Rect crop = ReferenceGeometry.safeCropRect(r, boxes);
                sb.append(crop).append(";");
            }
            System.out.println(sb);
        }
    }
}
