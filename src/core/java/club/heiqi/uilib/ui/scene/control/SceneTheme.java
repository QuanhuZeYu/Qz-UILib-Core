package club.heiqi.uilib.ui.scene.control;

import java.util.Objects;
import club.heiqi.uilib.ui.scene.text.TextStyle;
import club.heiqi.uilib.ui.scene.motion.MotionSpec;

/** 不可变主题及其度量来源；密度合同见specs/scene/2026-10-18-uilib-density-spec.md。 */
public final class SceneTheme {
    private static final MotionSpec DEFAULT_FEEDBACK = MotionSpec.tween(140_000_000L, MotionSpec.SMOOTH);
    private static final MotionSpec DEFAULT_SPATIAL = MotionSpec.spring(.28, .82);
    public final TextStyle textStyle;
    public final MotionSpec feedbackMotion, spatialMotion;
    public final int panel, button, hover, pressed, focus, disabled, disabledText;
    public final int tooltip, tooltipText, padding, gap;
    public final SceneDensity density;
    public final SceneControlSize controlSize;
    public final boolean workbench;
    private final TextStyle baseTextStyle;
    private final int basePadding, baseGap;
    private final boolean inheritedText, inheritedPadding, inheritedGap;

    /** 将传入字体与像素作为作者值，角色仅解析继承的控件度量。 */
    public SceneTheme(TextStyle textStyle, int panel, int button, int hover, int pressed, int focus,
            int disabled, int disabledText, int tooltip, int tooltipText, int padding, int gap) {
        this(textStyle, panel, button, hover, pressed, focus, disabled, disabledText, tooltip, tooltipText,
                padding, gap, DEFAULT_FEEDBACK, DEFAULT_SPATIAL, SceneDensity.COMFORTABLE, SceneControlSize.REGULAR,
                false, false, false, false);
    }
    private SceneTheme(TextStyle textStyle, int panel, int button, int hover, int pressed, int focus,
            int disabled, int disabledText, int tooltip, int tooltipText, int padding, int gap,
            MotionSpec feedback, MotionSpec spatial, SceneDensity density, SceneControlSize size,
            boolean inheritedText, boolean inheritedPadding, boolean inheritedGap, boolean workbench) {
        this.workbench = workbench;
        this.density = Objects.requireNonNull(density, "控件密度");
        this.controlSize = Objects.requireNonNull(size, "控件尺寸角色");
        this.feedbackMotion = Objects.requireNonNull(feedback, "主题反馈动效");
        this.spatialMotion = Objects.requireNonNull(spatial, "主题空间动效");
        this.baseTextStyle = Objects.requireNonNull(textStyle, "textStyle");
        if (padding < 0 || gap < 0) throw new IllegalArgumentException("主题间距不能为负");
        this.basePadding = padding; this.baseGap = gap;
        this.inheritedText = inheritedText; this.inheritedPadding = inheritedPadding; this.inheritedGap = inheritedGap;
        float scale = density.textScale * size.textScale;
        this.textStyle = inheritedText && scale != 1 ? textStyle.withEm(textStyle.logicalEm * scale) : textStyle;
        this.padding = inheritedPadding ? spacing(padding) : padding;
        this.gap = inheritedGap ? spacing(gap) : gap;
        this.panel = panel; this.button = button; this.hover = hover; this.pressed = pressed; this.focus = focus;
        this.disabled = disabled; this.disabledText = disabledText; this.tooltip = tooltip; this.tooltipText = tooltipText;
    }
    static SceneTheme defaults(TextStyle style, int panel, int button, int hover, int pressed, int focus,
            int disabled, int disabledText, int tooltip, int tooltipText, int padding, int gap) {
        return new SceneTheme(style, panel, button, hover, pressed, focus, disabled, disabledText, tooltip, tooltipText,
                padding, gap, DEFAULT_FEEDBACK, DEFAULT_SPATIAL, SceneDensity.COMFORTABLE, SceneControlSize.REGULAR,
                true, true, true, false);
    }
    /** 显式选择的标准预设保留原有字号；未指定主题的页面由 ThemeMode 提供基准。 */
    public static SceneTheme light() {
        return standard(false, 18);
    }

    public static SceneTheme dark() {
        return standard(true, 18);
    }

    static SceneTheme page(boolean dark) {
        return standard(dark, 16);
    }

    /** 供多栏编辑器使用，保留页面基准字号与密度继承，蓝色指示选中、焦点和主操作。 */
    public static SceneTheme workbench(boolean dark) {
        SceneColors colors = dark ? SceneColors.WORKBENCH_DARK : SceneColors.WORKBENCH_LIGHT;
        TextStyle style = new TextStyle("default", 16, colors.text)
                .withDefaultHighlightColor(dark ? 0x887a5a16 : 0x88ffd54f);
        return new SceneTheme(style, colors.background, colors.surface, colors.hover, colors.pressed,
                colors.accent, colors.border, colors.muted, colors.text, colors.background, 6, 6,
                DEFAULT_FEEDBACK, DEFAULT_SPATIAL, SceneDensity.COMFORTABLE, SceneControlSize.REGULAR,
                true, true, true, true);
    }

    private static SceneTheme standard(boolean dark, int em) {
        SceneColors colors = dark ? SceneColors.DARK : SceneColors.LIGHT;
        int highlight = dark ? 0x887a5a16 : 0x88ffd54f;
        return defaults(new TextStyle("default", em, colors.text).withDefaultHighlightColor(highlight),
                colors.background, colors.hover, colors.selected, colors.pressed, colors.accent,
                colors.border, colors.muted, colors.text, colors.background, 8, 8);
    }

    public SceneTheme withDensity(SceneDensity value) {
        return copy(baseTextStyle, inheritedText, feedbackMotion, spatialMotion, value, controlSize);
    }
    public SceneTheme withControlSize(SceneControlSize value) {
        return copy(baseTextStyle, inheritedText, feedbackMotion, spatialMotion, density, value);
    }
    public SceneTheme withMotion(MotionSpec feedback, MotionSpec spatial) {
        return copy(baseTextStyle, inheritedText, feedback, spatial, density, controlSize);
    }
    public SceneTheme withTextStyle(TextStyle style) {
        return copy(style, false, feedbackMotion, spatialMotion, density, controlSize);
    }
    /** 只替换角色色；字号、间距的声明来源及密度、尺寸和动效角色完整延续。 */
    public SceneTheme withColors(int panel, int button, int hover, int pressed, int focus,
            int disabled, int disabledText, int tooltip, int tooltipText) {
        return new SceneTheme(baseTextStyle, panel, button, hover, pressed, focus, disabled, disabledText,
                tooltip, tooltipText, basePadding, baseGap, feedbackMotion, spatialMotion, density, controlSize,
                inheritedText, inheritedPadding, inheritedGap, workbench);
    }
    private SceneTheme copy(TextStyle style, boolean inheritText, MotionSpec feedback, MotionSpec spatial,
            SceneDensity density, SceneControlSize size) {
        return new SceneTheme(style, panel, button, hover, pressed, focus, disabled, disabledText, tooltip, tooltipText,
                basePadding, baseGap, feedback, spatial, density, size, inheritText, inheritedPadding, inheritedGap, workbench);
    }
    /** 现代视觉只映射配色和自己的默认基准，保留上游字体来源与角色。 */
    SceneTheme appearance(TextStyle style, int panel, int button, int hover, int pressed, int focus,
            int disabled, int disabledText, int tooltip, int tooltipText, int padding, int gap, boolean inheritPadding) {
        return new SceneTheme(style, panel, button, hover, pressed, focus, disabled, disabledText, tooltip, tooltipText,
                padding, gap, feedbackMotion, spatialMotion, density, controlSize, inheritedText, inheritPadding, true, workbench);
    }
    TextStyle baseTextStyle() { return baseTextStyle; }
    int symbolPadding() { int value = Math.max(4, basePadding / 2); return inheritedPadding ? spacing(value) : value; }
    int spacing(int value) { return Math.round(value * density.spacingScale * controlSize.spacingScale); }
    public SceneControlMetrics metrics(SceneControlMetrics.Kind kind) { return metrics(kind, textStyle); }
    /** effectiveStyle 为节点已解析的完整字体，几何度量按该字体计算。 */
    public SceneControlMetrics metrics(SceneControlMetrics.Kind kind, TextStyle effectiveStyle) {
        return new SceneControlMetrics(this, Objects.requireNonNull(kind, "控件族"), Objects.requireNonNull(effectiveStyle, "有效字体"));
    }
}
