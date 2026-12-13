import com.arkrecruit.core.RecruitSolver;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * Kotlin 移植版 RecruitSolver 的输出导出器，输出格式与 ReferenceDump 完全一致。
 * 数据从同一 operators.xml 解析，构造 RecruitSolver.Op 列表 ——
 * 绕过 JSON 加载路径，纯粹比对求解算法本身。
 */
public class KotlinDump {
    public static void main(String[] args) throws Exception {
        String xml = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        List<String> rows = new ArrayList<>();
        Matcher m = Pattern.compile("<item>([^<]+)</item>").matcher(xml);
        while (m.find()) rows.add(m.group(1));

        List<RecruitSolver.Op> ops = new ArrayList<>();
        for (String line : rows) {
            String[] p = line.split("\\|");
            List<String> tags = Arrays.asList(p[2].split(","));
            ops.add(new RecruitSolver.Op(p[0], Integer.parseInt(p[1].trim()), tags));
        }
        RecruitSolver solver = new RecruitSolver(ops);

        Scanner sc = new Scanner(System.in, "UTF-8");
        while (sc.hasNextLine()) {
            String line = sc.nextLine().trim();
            if (line.isEmpty()) continue;
            List<String> tags = Arrays.asList(line.split(","));
            List<RecruitSolver.Combo> combos = solver.analyze(tags, RecruitSolver.MAX_TAGS);
            System.out.println("INPUT " + line);
            for (RecruitSolver.Combo c : combos) {
                StringBuilder sb = new StringBuilder();
                sb.append("  COMBO ").append(String.join("+", c.getTags()));
                sb.append(" | g=").append(c.getGuaranteed());
                sb.append(" c=").append(c.getCeiling());
                sb.append(" n=").append(c.getCount());
                sb.append(" t=").append(c.getMinTime());
                sb.append(" f=").append(c.getTimeFloor());
                sb.append(" w=").append(c.getWastedOnLongRun() ? 1 : 0);
                sb.append(" m=").append(c.getSupportMech() ? 1 : 0);
                sb.append(" r=").append(c.getHasRareTag() ? 1 : 0);
                List<Integer> rs = new ArrayList<>(c.getByRarity().keySet());
                Collections.sort(rs);
                sb.append(" pool=");
                for (int r : rs) {
                    List<String> names = new ArrayList<>(c.getByRarity().get(r));
                    Collections.sort(names);
                    sb.append(r).append(':').append(String.join(".", names)).append(';');
                }
                System.out.println(sb);
            }
        }
    }
}
