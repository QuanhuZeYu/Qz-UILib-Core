package club.heiqi.uilib.ui.scene.text.unicode;

import com.ibm.icu.text.BreakIterator;
import com.ibm.icu.util.ULocale;
import java.io.IOException;
import java.util.Objects;
import java.util.Arrays;

/** 以 ICU76/Unicode16 和 Emoji17 RGI 补充提供纯 Unicode 字素边界。 */
public final class UnicodeGraphemes {
    private UnicodeGraphemes() {}

    /** 返回稳定且原子读取的不可变快照；调用方在所属域协调替换并显式通知字体服务刷新。 */
    public interface Source {
        Profile snapshot();
    }

    public static final class Profile {
        public final EmojiData emoji;

        public Profile(EmojiData emoji) {
            this.emoji = Objects.requireNonNull(emoji, "emoji");
        }

        public int[] boundaries(String text) {
            BreakIterator iterator = BreakIterator.getCharacterInstance(ULocale.ROOT);
            iterator.setText(text);
            // ICU 顺序给出边界；RGI 只会合并其内部边界，无需为每个 UTF-16 位置建树。
            int[] boundaries = new int[text.length() + 1];
            int count = 0;
            int combinedEnd = 0;
            for (int b = iterator.first(); b != BreakIterator.DONE; b = iterator.next()) {
                if (b < combinedEnd) continue;
                boundaries[count++] = b;
                if (b < text.length()) combinedEnd = emoji.sequenceEnd(text, b, text.length());
            }
            return count == boundaries.length ? boundaries : Arrays.copyOf(boundaries, count);
        }
    }

    private static final class Bundled {
        static final Profile PROFILE = load();

        private static Profile load() {
            try {
                return new Profile(EmojiData.bundled(UnicodeGraphemes.class.getClassLoader()));
            } catch (IOException error) {
                throw new IllegalStateException("Unicode资源无法载入", error);
            }
        }
    }

    public static Profile bundled() {
        return Bundled.PROFILE;
    }

    public static Source defaults() {
        return UnicodeGraphemes::bundled;
    }

    public static Source fixed(Profile value) {
        Objects.requireNonNull(value, "profile");
        return () -> value;
    }
}
