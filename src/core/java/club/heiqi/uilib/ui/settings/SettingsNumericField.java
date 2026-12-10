package club.heiqi.uilib.ui.settings;

import club.heiqi.uilib.ui.config.ConfigNumberRange;
import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.reactive.Signal;
import club.heiqi.uilib.ui.scene.control.SceneAppearance;
import club.heiqi.uilib.ui.scene.control.SceneControlMetrics;
import club.heiqi.uilib.ui.scene.control.SceneField;
import club.heiqi.uilib.ui.scene.control.SceneSlider;
import club.heiqi.uilib.ui.scene.host.ScenePageContext;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.runtime.NodeBinding;
import club.heiqi.uilib.ui.scene.semantics.SceneSemantics;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.function.Consumer;

/** 组合原始文本与正式滑杆；临时手势归 SceneSlider，值始终从业务草稿读取。 */
final class SettingsNumericField {
    private SettingsNumericField() {}

    static void validate(ConfigNumberRange range, double step, boolean slider) {
        Objects.requireNonNull(range, "range");
        if (!Double.isFinite(step) || step <= 0) {
            throw new IllegalArgumentException("数值步长必须是有限正数");
        }
        if (slider && !Double.isFinite(range.maximum() - range.minimum())) {
            throw new IllegalArgumentException("滑杆上下限之差必须是有限数");
        }
        if (slider && range.integer() && (range.minimum() != Math.rint(range.minimum())
                || range.maximum() != Math.rint(range.maximum()) || step != Math.rint(step))) {
            throw new IllegalArgumentException("整数滑杆的上下限和步长必须是整数");
        }
    }

    static SceneField.Content content(ScenePageContext context, SceneAppearance style,
            ReadableSignal<String> label, ReadableSignal<String> description, ReadableSignal<String> error,
            SceneNode editor, ReadableSignal<String> raw, Consumer<String> change, ConfigNumberRange range,
            double step, boolean slider, ReadableSignal<Boolean> enabled) {
        SceneNode view = style.field(editor);
        if (!slider) {
            return new SceneField.Content(view, editor, null);
        }
        ReadableSignal<Double> parsed = context.domain().computed(style.scope, () -> parse(raw.get(), range));
        Signal<Boolean> reconcile = context.domain().signal(false);
        int scale = Math.max(0, Math.max(BigDecimal.valueOf(step).scale(),
                Math.max(BigDecimal.valueOf(range.minimum()).scale(), BigDecimal.valueOf(range.maximum()).scale())));
        SceneNode track = SceneSlider.create(context, () -> {
            reconcile.get();
            Double current = parsed.get();
            return new SceneSlider.Model(range.minimum(), range.maximum(), step,
                    current == null ? range.minimum() : current, enabled.get() && current != null);
        }, value -> {
            if (enabled.get() && parsed.get() != null && range.test(value)) {
                // 只消除滑杆计算的十进制尾差；文本输入不经过步长舍入。
                change.accept(BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP)
                        .stripTrailingZeros().toPlainString());
            }
        }, value -> {
            // 即便业务拒绝同值意图，也在手势结束后重读权威草稿。
            reconcile.set(!reconcile.get());
        }, () -> style.colors.get().source)
                .bind(NodeBinding.semantics(() -> SceneSemantics.builder()
                        .name(label.get())
                        .description(description.get() + (error.get().isEmpty() ? "" : "\n" + error.get()))
                        .build()));
        SceneNode content = SceneAppearance.column(0).add(view).add(track)
                .bind(NodeBinding.value(() -> style.colors.get().source.metrics(SceneControlMetrics.Kind.FIELD).gap,
                        SceneNode::gap));
        return new SceneField.Content(content, editor, null);
    }

    private static Double parse(String raw, ConfigNumberRange range) {
        try {
            double value = Double.parseDouble(raw);
            return range.test(value) ? value : null;
        } catch (NumberFormatException failure) {
            return null;
        }
    }
}
