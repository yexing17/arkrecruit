import com.ark.recruit.Recruit;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * 参考实现（原版 Recruit.java）的输出导出器。
 * 输入：operators.xml 路径 + 标签组合列表（stdin，每行一组，逗号分隔）
 * 输出：每组输入的全部 Combo 关键字段，格式与 KotlinDump 完全一致。
 */
public class ReferenceDump {
    public static void main(String[] args) throws Exception {
        String xml = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        List<String> rows = new ArrayList<>();
        Matcher m = Pattern.compile("<item>([^<]+)</item>").matcher(xml);
        while (m.find()) rows.add(m.group(1));
        Recruit.load(rows.toArray(new String[0]));

        Scanner sc = new Scanner(System.in, "UTF-8");
        while (sc.hasNextLine()) {
            String line = sc.nextLine().trim();
            if (line.isEmpty()) continue;
            String[] tags = line.split(",");
            List<Recruit.Combo> combos = Recruit.analyze(tags, Recruit.MAX_TAGS);
            System.out.println("INPUT " + line);
            for (Recruit.Combo c : combos) {
                StringBuilder sb = new StringBuilder();
                sb.append("  COMBO ").append(String.join("+", c.tags));
                sb.append(" | g=").append(c.guaranteed);
                sb.append(" c=").append(c.ceiling);
                sb.append(" n=").append(c.count);
                sb.append(" t=").append(c.minTime);
                sb.append(" f=").append(c.timeFloor);
                sb.append(" w=").append(c.wastedOnLongRun ? 1 : 0);
                sb.append(" m=").append(c.supportMech ? 1 : 0);
                sb.append(" r=").append(c.hasRareTag ? 1 : 0);
                // byRarity 内容也参与比对：星级->排序后的名单
                List<Integer> rs = new ArrayList<>(c.byRarity.keySet());
                Collections.sort(rs);
                sb.append(" pool=");
                for (int r : rs) {
                    List<String> names = new ArrayList<>(c.byRarity.get(r));
                    Collections.sort(names);
                    sb.append(r).append(':').append(String.join(".", names)).append(';');
                }
                System.out.println(sb);
            }
        }
    }
}
