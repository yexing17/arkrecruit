import com.arkrecruit.core.TagCorrector;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;

/**
 * Kotlin TagCorrector 的 golden 导出器。
 *
 * 与 tools/difftest/KtCorrectDump.java 的区别：加载 tags.json 的完整标签表与
 * ocrAliases（原夹具用空别名表，从未覆盖别名路径），并额外输出
 * hasExactLine 与 extractTagsFromWholeText 的结果。
 *
 * 用法：KtCorrectorDump <validtags.txt> <aliases.tsv>
 *   validtags.txt：每行一个合法标签
 *   aliases.tsv：每行「错字形态<TAB>合法标签」
 * 输入：每行一条，⏎ 表示换行；空行是合法输入。
 */
public class KtCorrectorDump {
    public static void main(String[] args) throws Exception {
        List<String> valid = new ArrayList<>();
        for (String ln : Files.readAllLines(Paths.get(args[0]), StandardCharsets.UTF_8)) {
            if (!ln.isEmpty()) valid.add(ln);
        }

        Map<String, List<String>> aliases = new LinkedHashMap<>();
        for (String ln : Files.readAllLines(Paths.get(args[1]), StandardCharsets.UTF_8)) {
            if (ln.isEmpty()) continue;
            int tab = ln.indexOf('\t');
            if (tab < 0) throw new IllegalArgumentException("别名行缺少 TAB: " + ln);
            String form = ln.substring(0, tab);
            String tag = ln.substring(tab + 1);
            aliases.computeIfAbsent(tag, k -> new ArrayList<>()).add(form);
        }

        TagCorrector c = new TagCorrector(valid, aliases);
        System.out.println("AMBIGUOUS " + String.join(",", c.getAmbiguousShortTags()));

        Scanner sc = new Scanner(System.in, "UTF-8");
        while (sc.hasNextLine()) {
            String line = sc.nextLine();
            String raw = line.replace("⏎", "\n");
            String norm = c.normalize(raw);
            List<String> plaus = c.plausibleTags(raw);
            boolean exact = c.isExactTag(raw);
            List<String> exactTags = new ArrayList<>();
            for (String t : valid) {
                if (c.hasExactLine(raw, t)) exactTags.add(t);
            }
            List<String> extract = c.extractTagsFromWholeText(raw);
            System.out.println(
                "IN=" + line
                    + " | norm=" + norm
                    + " | plaus=" + String.join("/", plaus)
                    + " | exact=" + exact
                    + " | hasExact=" + String.join(",", exactTags)
                    + " | extract=" + String.join("/", extract));
        }
    }
}
