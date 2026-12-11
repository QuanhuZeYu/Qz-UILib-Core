package club.heiqi.uilib.ui.settings;

import club.heiqi.uilib.ui.config.ConfigNumberRange;
import club.heiqi.uilib.ui.reactive.Owner;
import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.reactive.Signal;
import club.heiqi.uilib.ui.scene.control.*;
import club.heiqi.uilib.ui.scene.edit.SceneEditState;
import club.heiqi.uilib.ui.scene.host.ScenePageContext;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.layout.Size;
import club.heiqi.uilib.ui.scene.runtime.NodeBinding;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** 通用字段组合；值与校验属于业务，语义、编辑及主题沿正式控件。 */
public final class SettingsFields {
    private final ScenePageContext context;
    private final ReadableSignal<SceneTheme> theme;
    private SceneColorPicker.Labels colorLabels = SceneColorPicker.defaultLabels();
    private ReadableSignal<?> colorSource;

    public SettingsFields(ScenePageContext context) {
        this(context, Objects.requireNonNull(context, "context").theme());
    }

    /** 为字段提供完整局部预览主题，页面与宿主继续使用原主题来源。 */
    public SettingsFields(ScenePageContext context, ReadableSignal<SceneTheme> theme) {
        this.context = Objects.requireNonNull(context, "context");
        this.theme = Objects.requireNonNull(theme, "theme");
    }

    /** 颜色组合共用页面语言流，文案读取时仍追踪 Labels 内的 Signal。 */
    public SettingsFields colorLabels(SceneColorPicker.Labels labels) {
        colorLabels = Objects.requireNonNull(labels, "labels");
        return this;
    }

    /** 动态工作区可显式提供目标身份或重置代际，按对象引用比较；固定配置键无需设置。 */
    public SettingsFields colorSource(ReadableSignal<?> identity) {
        colorSource = Objects.requireNonNull(identity, "identity");
        return this;
    }

    public SceneNode row(ReadableSignal<String> label, ReadableSignal<String> description,
            SceneNode editor, ReadableSignal<String> error) {
        return row(label, description, new SceneField.Content(editor), error, false);
    }

    /** 复杂编辑保留正式控件、主焦点及尾部动作，标签和错误仍沿同一字段组合。 */
    public SceneNode row(ReadableSignal<String> label, ReadableSignal<String> description,
            SceneField.Content content, ReadableSignal<String> error, boolean inline) {
        return row(new SceneAppearance(context, theme), label, description, content, error, inline);
    }

    private SceneNode row(SceneAppearance style, ReadableSignal<String> label, ReadableSignal<String> description,
            SceneField.Content content, ReadableSignal<String> error, boolean inline) {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(error, "error");
        return SceneField.create(context, () -> style.colors.get().source,
                () -> new SceneField.Labels(label.get(), description.get(), error.get(), inline), content)
                .bind(NodeBinding.value(() -> style.colors.get().source.metrics(SceneControlMetrics.Kind.FIELD).gap,
                        SceneNode::gap))
                .own(style.scope);
    }

    /** 每次输入写入调用者的草稿 Signal；业务命令自行决定是否应用或保存。 */
    public SceneNode text(ReadableSignal<String> label, ReadableSignal<String> description,
            Signal<String> value, ReadableSignal<Boolean> enabled, ReadableSignal<String> error) {
        Objects.requireNonNull(value, "value");
        return text(label, description, value, value::set, enabled, error);
    }

    /** 文本草稿由业务持有，未完成输入与字段错误保留在同一工作区。 */
    public SceneNode text(ReadableSignal<String> label, ReadableSignal<String> description,
            ReadableSignal<String> value, Consumer<String> change, ReadableSignal<Boolean> enabled, ReadableSignal<String> error) {
        SceneAppearance style = new SceneAppearance(context, theme);
        SceneNode editor = textEditor(style, value, change, enabled);
        return row(style, label, description, new SceneField.Content(style.field(editor), editor, null), error, false);
    }

    /** 只读文本仍可聚焦、选择与复制；浏览资格和动态值由调用者提供。 */
    public SceneNode readOnlyText(ReadableSignal<String> label, ReadableSignal<String> description,
            ReadableSignal<String> value, ReadableSignal<Boolean> canBrowse, ReadableSignal<String> error) {
        SceneAppearance style = new SceneAppearance(context, theme);
        SceneNode editor = textEditor(style, value, ignored -> {}, canBrowse, () -> true);
        return row(style, label, description, new SceneField.Content(style.field(editor), editor, null), error, false);
    }

    private SceneNode textEditor(SceneAppearance style, ReadableSignal<String> value, Consumer<String> change,
            ReadableSignal<Boolean> enabled) {
        return textEditor(style, value, change, enabled, () -> false);
    }

    private SceneNode textEditor(SceneAppearance style, ReadableSignal<String> value, Consumer<String> change,
            ReadableSignal<Boolean> enabled, ReadableSignal<Boolean> readOnly) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(change, "change");
        Objects.requireNonNull(enabled, "enabled");
        Owner owner = style.scope.child();
        ReadableSignal<SceneTheme> editorTheme = () -> style.colors.get().editorTheme();
        SceneEditState state = new SceneEditState(context.domain(), value.get());
        Runnable synchronize = () -> {
            // 与 SceneEditState 单行入口共用规范化，使 reset 快照与业务草稿保持同值。
            String next = Objects.requireNonNull(value.get(), "字段草稿").replace("\r", "").replace("\n", "");
            // 此 Signal 本身就是业务草稿；显式放弃/恢复须结束旧输入联系，同值输入保留选区与历史。
            if (!next.equals(state.text().get())) {
                state.reset(next);
            }
        };
        context.domain().effect(owner, synchronize);
        return SceneTextField.create(context, state, editorTheme, readOnly,
                submission -> {
                    if (state.accept(submission, submission.text)) {
                        try {
                            change.accept(submission.text);
                        } finally {
                            synchronize.run();
                        }
                    }
                }, SceneTextField.SubmitPolicy.INPUT, () -> "", false)
                .size(Size.fill(1), Size.natural())
                .bind(NodeBinding.value(enabled, SceneNode::enabled))
                .own(owner);
    }

    public SceneNode number(ReadableSignal<String> label, ReadableSignal<String> description,
            Signal<String> raw, ConfigNumberRange range, double step, boolean slider,
            ReadableSignal<Boolean> enabled, ReadableSignal<String> error) {
        Objects.requireNonNull(raw, "raw");
        return number(label, description, raw, raw::set, range, step, slider, enabled, error);
    }

    /** 原始文本保留未完成输入；步长仅用于可选滑杆，不改写文本精度。 */
    public SceneNode number(ReadableSignal<String> label, ReadableSignal<String> description,
            ReadableSignal<String> raw, Consumer<String> change, ConfigNumberRange range, double step, boolean slider,
            ReadableSignal<Boolean> enabled, ReadableSignal<String> error) {
        SettingsNumericField.validate(range, step, slider);
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(error, "error");
        SceneAppearance style = new SceneAppearance(context, theme);
        SceneNode editor = textEditor(style, raw, change, enabled);
        SceneField.Content content = SettingsNumericField.content(context, style, label, description, error,
                editor, raw, change, range, step, slider, enabled);
        return row(style, label, description, content, error, false);
    }

    public SceneNode color(ReadableSignal<String> label, ReadableSignal<String> description,
            Signal<String> raw, ReadableSignal<Boolean> enabled, ReadableSignal<String> error) {
        Objects.requireNonNull(raw, "raw");
        return color(label, description, raw, raw::set, enabled, error);
    }

    /** 六位 HEX 原文由业务草稿持有；拾色器确认才递交新值，取消不回写旧值。 */
    public SceneNode color(ReadableSignal<String> label, ReadableSignal<String> description,
            ReadableSignal<String> raw, Consumer<String> change, ReadableSignal<Boolean> enabled,
            ReadableSignal<String> error) {
        return color(label, description, raw, change, enabled, error, rgb -> {});
    }

    /** 工作色仅投影到调用方的局部样例，关闭、外部重置或卸载以 null 撤下覆盖。 */
    public SceneNode color(ReadableSignal<String> label, ReadableSignal<String> description,
            ReadableSignal<String> raw, Consumer<String> change, ReadableSignal<Boolean> enabled,
            ReadableSignal<String> error, Consumer<Integer> preview) {
        SceneAppearance style = new SceneAppearance(context, theme);
        SceneColorPicker picker = new SceneColorPicker(context, raw, change).theme(theme)
                .name(label).enabled(enabled).labels(() -> colorLabels).preview(preview);
        if (colorSource != null) picker.sourceIdentity(colorSource);
        return row(style, label, description, picker.content(), error, false);
    }

    public SceneNode toggle(ReadableSignal<String> label, ReadableSignal<String> description,
            Signal<Boolean> value, ReadableSignal<Boolean> enabled, ReadableSignal<String> error) {
        Objects.requireNonNull(value, "value");
        return toggle(label, description, value, value::set, enabled, error);
    }

    /** 向业务递交更改意图，显示值从原来源重读，以反映业务实际接受结果。 */
    public SceneNode toggle(ReadableSignal<String> label, ReadableSignal<String> description,
            ReadableSignal<Boolean> value, Consumer<Boolean> change,
            ReadableSignal<Boolean> enabled, ReadableSignal<String> error) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(change, "change");
        Objects.requireNonNull(enabled, "enabled");
        SceneAppearance style = new SceneAppearance(context, theme);
        SceneNode editor = SceneSwitch.create(context, value, label, () -> switchTheme(style.colors.get(), value.get()), change, false)
                .bind(NodeBinding.value(enabled, SceneNode::enabled));
        return row(style, label, description, new SceneField.Content(editor), error, true);
    }

    private static SceneTheme switchTheme(SceneAppearance.Palette palette, boolean checked) {
        // Switch 自绘轨道，使用完整主题保持轨道与状态颜色。
        int thumb = checked ? palette.onPrimary : palette.dark ? palette.text : palette.background;
        return new SceneTheme(palette.textStyle.withColor(thumb), palette.background, 0, 0, 0,
                palette.primary, palette.border, palette.muted, palette.primary, palette.onPrimary,
                palette.source.padding, palette.source.gap)
                .withMotion(palette.source.feedbackMotion, palette.source.spatialMotion)
                .withDensity(palette.source.density).withControlSize(palette.source.controlSize);
    }

    public <K> SceneNode choice(ReadableSignal<String> label, ReadableSignal<String> description,
            ReadableSignal<List<SceneSelect.Option<K>>> options, Signal<K> value,
            ReadableSignal<Boolean> enabled, ReadableSignal<String> error) {
        Objects.requireNonNull(value, "value");
        return choice(label, description, options, value, value::set, enabled, error);
    }

    /** 将完整主题传给选择器，触发器的局部表面与所属弹层分别呈现。 */
    public <K> SceneNode choice(ReadableSignal<String> label, ReadableSignal<String> description,
            ReadableSignal<List<SceneSelect.Option<K>>> options, ReadableSignal<K> value, Consumer<K> change,
            ReadableSignal<Boolean> enabled, ReadableSignal<String> error) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(change, "change");
        Objects.requireNonNull(enabled, "enabled");
        SceneAppearance style = new SceneAppearance(context, theme);
        SceneNode editor = SceneSelect.create(context, options, value, change, label,
                () -> style.colors.get().source, false)
                .size(Size.fill(1), Size.natural())
                .bind(NodeBinding.value(enabled, SceneNode::enabled));
        return row(style, label, description, new SceneField.Content(style.field(editor), editor, null), error, false);
    }
}
