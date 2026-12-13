import com.arkrecruit.core.TagCorrector;
import java.util.*;

/** Kotlin 移植版驱动，输出格式与 RefCorrectDump 一致 */
public class KtCorrectDump {
    public static void main(String[] a) {
        TagCorrector c = new TagCorrector(TagCorrector.Companion.getDEFAULT_VALID_TAGS(), kotlin.collections.MapsKt.emptyMap());
        Scanner sc = new Scanner(System.in, "UTF-8");
        while (sc.hasNextLine()) {
            String line = sc.nextLine();
            String input = line.replace("⏎", "\n");
            String n = c.normalize(input);
            List<String> p = c.plausibleTags(input);
            boolean exact = c.isExactTag(input);
            System.out.println("IN=" + line + " | norm=" + n + " | plaus=" + String.join("/", p) + " | exact=" + exact);
        }
    }
}
