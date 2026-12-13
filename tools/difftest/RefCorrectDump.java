import java.util.*;

/** oracle 驱动：stdin 每行一个 OCR 输入，输出 normalize/plausibleTags/isExactTag 结果 */
public class RefCorrectDump {
    public static void main(String[] a) {
        Scanner sc = new Scanner(System.in, "UTF-8");
        while (sc.hasNextLine()) {
            String line = sc.nextLine();
            // 用 ⏎ 转义换行，模拟多行输入
            String input = line.replace("⏎", "\n");
            String n = ReferenceCorrector.normalize(input);
            List<String> p = ReferenceCorrector.plausibleTags(input);
            boolean exact = ReferenceCorrector.isExactTag(input);
            System.out.println("IN=" + line + " | norm=" + n + " | plaus=" + String.join("/", p) + " | exact=" + exact);
        }
    }
}
