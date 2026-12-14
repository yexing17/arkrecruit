import com.arkrecruit.core.RecruitSolver;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;

/**
 * Kotlin RecruitSolver 的 golden 导出器（小程序 TS 移植的 oracle）。
 *
 * 与 tools/difftest/KotlinDump.java 的区别：
 *   · 数据来自 data/operators.json 转出的 XML（156 人上线数据，而非 160 人参考集）；
 *   · 额外输出 match() 结果；
 *   · --extra 模式把 advice / summaryLine / countText / render 也写进 golden。
 *
 * 输出格式（行式，UTF-8）：
 *   INPUT <原始输入行>
 *     MATCH => 名字(星级),...
 *     COMBO a+b | g= c= n= t= f= w= m= r= | pool=1:名.名;...
 *     RENDER <base64>            （仅 --extra）
 */
public class KtSolverDump {
    public static void main(String[] args) throws Exception {
        String xml = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        boolean extra = args.length > 1 && args[1].equals("--extra");

        List<String> rows = new ArrayList<>();
        MatcherHolder m = new MatcherHolder(xml);
        while (m.find()) rows.add(m.group(1));

        List<RecruitSolver.Op> ops = new ArrayList<>();
        for (String line : rows) {
            String[] p = line.split("\\|");
            List<String> tags = Arrays.asList(p[2].split(","));
            ops.add(new RecruitSolver.Op(p[0], Integer.parseInt(p[1].trim()), tags));
        }
        RecruitSolver solver = new RecruitSolver(ops);

        java.util.Scanner sc = new java.util.Scanner(System.in, "UTF-8");
        while (sc.hasNextLine()) {
            String line = sc.nextLine();
            List<String> tags = Arrays.asList(line.split(",", -1));
            List<RecruitSolver.Combo> combos = solver.analyze(tags, RecruitSolver.MAX_TAGS);

            System.out.println("INPUT " + line);

            StringBuilder match = new StringBuilder("  MATCH => ");
            List<RecruitSolver.Op> matched = solver.match(tags);
            for (int i = 0; i < matched.size(); i++) {
                if (i > 0) match.append(',');
                RecruitSolver.Op op = matched.get(i);
                match.append(op.getName()).append('(').append(op.getRarity()).append(')');
            }
            System.out.println(match);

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
                sb.append(" | pool=");
                for (int r : rs) {
                    List<String> names = new ArrayList<>(c.getByRarity().get(r));
                    Collections.sort(names);
                    sb.append(r).append(':').append(String.join(".", names)).append(';');
                }
                if (extra) {
                    sb.append(" | adv=").append(b64(solver.advice(c)));
                    sb.append(" sum=").append(b64(solver.summaryLine(c)));
                    sb.append(" cnt=").append(b64(c.countText()));
                }
                System.out.println(sb);
            }

            if (extra) {
                System.out.println("  RENDER " + b64(solver.render(tags, combos, 4)));
            }
        }
    }

    private static String b64(String s) {
        return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    /** 避免在 main 里重复写 Pattern 样板 */
    private static final class MatcherHolder {
        private final java.util.regex.Matcher m;
        MatcherHolder(String xml) {
            m = java.util.regex.Pattern.compile("<item>([^<]+)</item>").matcher(xml);
        }
        boolean find() { return m.find(); }
        String group(int i) { return m.group(i); }
    }
}
