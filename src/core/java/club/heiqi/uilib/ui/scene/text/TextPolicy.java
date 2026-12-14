package club.heiqi.uilib.ui.scene.text;

import java.util.Objects;

/** 字体排版的方向、语言与断行请求。省略由 scene 选择保留内容，交共同字体管线最终整形；
 * 裁剪和滚动消费最终外盒；各策略保持完整簇与原文来源。 */
public final class TextPolicy {
    public enum Direction {
        AUTO,
        LTR,
        RTL
    }

    public enum Wrap {
        NONE,
        NORMAL,
        EMERGENCY
    }

    /** 硬换行与软折行独立；MARKER 保留来源文字，只投影为可见单行标记。 */
    public enum HardBreak {
        PRESERVE,
        MARKER
    }

    public final HardBreak hardBreak;
    public final Direction direction;
    public final Wrap wrap;
    public final String language;

    /** 正数像素制表位；0 使用四个真实空格 advance。 */
    public final float tabSize;

    /** 正数为显式行高；0 使用本行实际 face metrics。 */
    public final float lineHeight;

    public static final TextPolicy NORMAL =
            new TextPolicy(Direction.AUTO, Wrap.NORMAL, "und", 0, 0);

    /** 不软折行，保留硬换行；用于已有标签与宿主多硬行测量。 */
    public static final TextPolicy NO_WRAP = new TextPolicy(Direction.AUTO, Wrap.NONE, "und", 0, 0);

    public static final TextPolicy SINGLE_LINE =
            new TextPolicy(Direction.AUTO, Wrap.NONE, "und", 0, 0, HardBreak.MARKER);

    private final int hash;

    public TextPolicy(
            Direction direction, Wrap wrap, String language, float tabSize, float lineHeight) {
        this(direction, wrap, language, tabSize, lineHeight, HardBreak.PRESERVE);
    }

    public TextPolicy(
            Direction direction,
            Wrap wrap,
            String language,
            float tabSize,
            float lineHeight,
            HardBreak hardBreak) {
        this.hardBreak = Objects.requireNonNull(hardBreak, "hardBreak");
        this.direction = Objects.requireNonNull(direction, "direction");
        this.wrap = Objects.requireNonNull(wrap, "wrap");
        this.language = Objects.requireNonNull(language, "language");
        if (!Float.isFinite(tabSize)
                || tabSize < 0
                || !Float.isFinite(lineHeight)
                || lineHeight < 0) throw new IllegalArgumentException("制表位和行高必须为有限非负数");
        this.tabSize = tabSize;
        this.lineHeight = lineHeight;
        hash = Objects.hash(direction, wrap, this.language, tabSize, lineHeight, hardBreak);
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof TextPolicy)) return false;
        TextPolicy p = (TextPolicy) other;
        return direction == p.direction
                && wrap == p.wrap
                && hardBreak == p.hardBreak
                && language.equals(p.language)
                && Float.compare(tabSize, p.tabSize) == 0
                && Float.compare(lineHeight, p.lineHeight) == 0;
    }

    @Override
    public int hashCode() {
        return hash;
    }
}
