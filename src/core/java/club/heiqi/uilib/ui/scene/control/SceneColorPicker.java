package club.heiqi.uilib.ui.scene.control;

import club.heiqi.uilib.ui.reactive.*;
import club.heiqi.uilib.ui.scene.edit.SceneEditState;
import club.heiqi.uilib.ui.scene.host.ScenePageContext;
import club.heiqi.uilib.ui.scene.layout.SceneLayouts;
import club.heiqi.uilib.ui.scene.layout.Size;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.runtime.BindingActivation;
import club.heiqi.uilib.ui.scene.runtime.MountHandle;
import club.heiqi.uilib.ui.scene.runtime.NodeBinding;
import java.util.*;
import java.util.function.Consumer;

/** 受控 RGB 字段与本地拾色会话；只有确认发布新值，关闭只撤下局部预览。
 * 声明选项在 create/content 前配置，运行时变化由传入的 Signal 驱动。 */
public final class SceneColorPicker {
    public enum Text {
        OPEN, TITLE, HELP, ORIGINAL, CURRENT, INVALID_ORIGINAL, LAST_VALID, HEX, RED, GREEN, BLUE,
        HUE, SATURATION, VALUE, INVALID_HEX, INVALID_CHANNEL, PRESETS, RECENT, CONFIRM, CANCEL, COPY, SELECT_COPY
    }

    /** 可由页面语言流提供，所有内置文案均经过这一入口。 */
    @FunctionalInterface public interface Labels {
        String text(Text key);
    }

    private final ScenePageContext page;
    private final ReadableSignal<String> raw;
    private final Consumer<String> change;
    private final Object defaultSourceIdentity = new Object();
    private ReadableSignal<?> sourceIdentity = () -> defaultSourceIdentity;
    private ReadableSignal<SceneTheme> theme;
    private ReadableSignal<Boolean> enabled = () -> true;
    private ReadableSignal<String> name = () -> "RGB";
    private ReadableSignal<Labels> labels = SceneColorPicker::defaultLabels;
    private ReadableSignal<List<Integer>> presets = () -> Arrays.asList(0xffffff, 0x18181b, 0xef4444, 0xf59e0b, 0x22c55e, 0x3b82f6);
    private Consumer<Integer> preview = color -> {};
    private Consumer<String> copy;
    private SceneField.Content content;

    public SceneColorPicker(ScenePageContext page, ReadableSignal<String> raw, Consumer<String> change) {
        this.page = Objects.requireNonNull(page, "page");
        page.domain().checkWrite();
        this.raw = Objects.requireNonNull(raw, "raw");
        this.change = Objects.requireNonNull(change, "change");
        theme = page.theme();
    }

    /** 显式受控来源身份/代际，按引用身份 == 比较；同 token 表示同一编辑目标。
     * 默认使用组件独有的固定身份，动态切换目标的调用方提供稳定对象或新代际对象。 */
    public SceneColorPicker sourceIdentity(ReadableSignal<?> identity) {
        sourceIdentity = Objects.requireNonNull(identity, "identity");
        return this;
    }

    public SceneColorPicker theme(ReadableSignal<SceneTheme> theme) {
        this.theme = Objects.requireNonNull(theme);
        return this;
    }

    public SceneColorPicker enabled(ReadableSignal<Boolean> enabled) {
        this.enabled = Objects.requireNonNull(enabled);
        return this;
    }

    public SceneColorPicker name(ReadableSignal<String> name) {
        this.name = Objects.requireNonNull(name);
        return this;
    }

    public SceneColorPicker labels(ReadableSignal<Labels> labels) {
        this.labels = Objects.requireNonNull(labels);
        return this;
    }

    public SceneColorPicker presets(ReadableSignal<List<Integer>> presets) {
        this.presets = Objects.requireNonNull(presets);
        return this;
    }

    /** 仅本地预览，null 表示撤下覆盖；打开、编辑、关闭及卸载都在可写输入/绑定阶段发布。 */
    public SceneColorPicker preview(Consumer<Integer> preview) {
        this.preview = Objects.requireNonNull(preview);
        return this;
    }

    /** 可选正式宿主复制动作；默认聚焦并选择 HEX，随后通过原文本复制命令完成。 */
    public SceneColorPicker copy(Consumer<String> copy) {
        this.copy = Objects.requireNonNull(copy);
        return this;
    }

    public SceneNode create() { return content().view; }

    /** 外壳、主编辑目标及尾部动作复用既有字段合同，同一组件只创建一份逻辑树。 */
    public SceneField.Content content() {
        if (content == null) content = new View().build();
        return content;
    }

    private String text(Text key) { return Objects.requireNonNull(labels.get().text(key), "颜色文案"); }

    private final class View {
        final SceneAppearance style = new SceneAppearance(page, () -> theme.get());
        final Signal<Boolean> open = page.domain().signal(false);
        final Signal<String> original = page.domain().signal(raw.get());
        // 来源捕获按引用保存，不经过 Signal 的值相等去重。
        Object originalIdentity;
        final Signal<List<Integer>> recent = page.domain().signal(Collections.emptyList());
        final SceneColorEditState state = new SceneColorEditState(page.domain(), raw.get());
        SceneNode plane, hexNode;
        SceneColorPlane planeControl;
        SceneEditState hexEdit;
        Integer previewValue;

        SceneField.Content build() {
            SceneNode editor = editor(raw, value -> change.accept(value), enabled, () -> "#RRGGBB", null);
            SceneNode swatch = swatch(() -> SceneColorMath.parse(raw.get()));
            SceneNode triggerContent = SceneAppearance.row(0).add(swatch);
            SceneNode trigger = SceneButton.createModern(page, () -> name.get() + " · " + text(Text.OPEN),
                    triggerContent, style.colors, this::begin, SceneAppearance.Role.OUTLINE, open);
            SceneControlBindings.command(trigger, SceneCommand.of(enabled, this::begin));
            SceneNode layer = SceneLayer.create(page,
                    () -> new SceneLayer.Policy(0, SceneLayer.Participation.TARGETS_ONLY),
                    (node, source, viewport, size) -> viewport,
                    Arrays.asList(page.viewportWidth(), page.viewportHeight()))
                    .size(Size.fill(1), Size.fill(1)).add(dialog());
            trigger.add(layer);
            layer.bind((runtime, node, owner) -> {
                MountHandle sourceMount = runtime.captureMount(trigger);
                SceneNode pageRoot = trigger;
                while (pageRoot.parent() != null) pageRoot = pageRoot.parent();
                // 同原选择弹层：订阅首个旧快照不判断新层，从下一份共同几何结束失源会话。
                final boolean[] subscribing = {true};
                owner.own(runtime.observeGeometry(pageRoot, geometry -> {
                    if (!subscribing[0] && open.get() && (!sourceMount.active() || !sourcePresent(trigger)
                            || geometry == null || !geometry.layerSourceAvailable(node))) close();
                }));
                subscribing[0] = false;
                final boolean[] present = {true};
                final Observation[] observer = new Observation[1];
                observer[0] = page.domain().observe(owner, () -> {
                    runtime.interactionRevision().get();
                    present[0] = sourcePresent(trigger);
                }, () -> {
                    observer[0].refresh();
                    if (open.get() && (!sourceMount.active() || !present[0])) close();
                });
                observer[0].refresh();
                return new BindingActivation() {
                    public void refresh() {}
                    public void close() { View.this.close(); }
                };
            });
            SceneNode view = SceneAppearance.row(8).size(Size.fill(1), Size.natural())
                    .add(style.field(editor)).add(trigger).own(style.scope);
            view.bind((runtime, node, owner) -> {
                page.domain().effect(owner, () -> {
                    String source = raw.get();
                    Object identity = sourceIdentity.get();
                    boolean available = enabled.get();
                    if (open.get() && (!available || !source.equals(original.get())
                            || identity != originalIdentity)) close();
                });
                return new BindingActivation() {
                    public void refresh() {}
                    public void close() { View.this.close(); }
                };
            });
            return new SceneField.Content(view, editor, null);
        }

        private boolean sourcePresent(SceneNode trigger) {
            if (trigger.runtime() != page.runtime()) return false;
            for (SceneNode cursor = trigger; cursor != null; cursor = cursor.parent()) {
                if (!cursor.visible() || !cursor.enabled() || cursor.destroyed()) return false;
                SceneLayer.Policy policy = cursor.control() == null ? null : cursor.control().layerPolicy(cursor);
                if (policy != null && policy.participation == SceneLayer.Participation.PASSIVE) return false;
            }
            return true;
        }

        private void begin() {
            if (!enabled.get() || open.get()) return;
            String source = raw.get();
            original.set(source);
            originalIdentity = sourceIdentity.get();
            planeControl.endSession();
            state.reset(source);
            open.set(true);
            changed();
        }

        private void close() {
            if (planeControl != null) planeControl.endSession();
            boolean wasOpen = open.get();
            open.set(false);
            previewValue = null;
            if (wasOpen) preview.accept(null);
        }

        private void changed() {
            if (!open.get()) return;
            SceneColorEditState.Snapshot value = state.snapshot().get();
            Integer next = value.valid() ? value.rgb : null;
            if (Objects.equals(previewValue, next)) return;
            previewValue = next;
            try {
                preview.accept(next);
            } catch (RuntimeException | Error failure) {
                open.set(false);
                previewValue = null;
                try {
                    preview.accept(null);
                } catch (RuntimeException | Error cleanup) {
                    if (cleanup != failure) failure.addSuppressed(cleanup);
                }
                throw failure;
            }
        }

        private void accept() {
            if (!open.get() || !enabled.get() || !state.snapshot().get().valid()) return;
            if (!currentSource()) {
                close();
                return;
            }
            int rgb = state.snapshot().get().rgb;
            // 先结束本地范围；业务回调失败也不保留输入卡态，不回写旧权威。
            close();
            // 撤下预览的业务回调也可能切换目标，因此发布更改前再核验一次。
            if (!enabled.get() || !currentSource()) return;
            change.accept(SceneColorMath.hex(rgb));
            List<Integer> values = new ArrayList<>(recent.get());
            values.remove(Integer.valueOf(rgb));
            values.add(0, rgb);
            recent.set(Collections.unmodifiableList(new ArrayList<>(values.subList(0, Math.min(8, values.size())))));
        }

        private boolean currentSource() {
            return original.get().equals(raw.get()) && originalIdentity == sourceIdentity.get();
        }

        private SceneNode dialog() {
            planeControl = new SceneColorPlane(page, state, () -> theme.get(),
                    () -> name.get() + " · " + text(Text.TITLE), () -> text(Text.HELP), this::changed);
            plane = new SceneNode().size(Size.fill(1), Size.natural()).focusable(true).clickFocus(true)
                    .control(planeControl);
            SceneNode controls = channelControls().bind(NodeBinding.value(style.colors, (node, palette) ->
                    node.size(Size.fill(1).bounds(0, Math.round(palette.textStyle.logicalEm * 18)), Size.natural())));
            SceneNode body = SceneAppearance.column(12).size(Size.fill(1), Size.fill(1)).clip(true).scrollable(true)
                    .add(SceneLayouts.split(plane, controls, () -> new SceneLayouts.SplitOptions(
                            Math.round(style.colors.get().textStyle.logicalEm * 18), 12)))
                    .add(style.label(() -> text(Text.PRESETS), .9f, true)).add(swatches(presets))
                    .add(style.label(() -> text(Text.RECENT), .9f, true).bind(NodeBinding.value(
                            () -> !recent.get().isEmpty(), SceneNode::visible))).add(swatches(recent));
            SceneNode header = SceneAppearance.column(4)
                    .add(style.label(() -> name.get() + " · " + text(Text.TITLE), 1.15f, false))
                    .add(style.label(() -> text(Text.HELP), .85f, true));
            SceneNode footer = SceneLayouts.wrap(8)
                    .add(style.action(() -> text(Text.CANCEL), null, this::close, SceneAppearance.Role.OUTLINE))
                    .add(style.action(() -> text(Text.CONFIRM), null, SceneCommand.of(
                            () -> open.get() && enabled.get() && state.snapshot().get().valid(), this::accept),
                            SceneAppearance.Role.PRIMARY));
            return SceneDialog.create(page, () -> theme.get(), open, () -> new SceneDialog.Options(
                    name.get() + " · " + text(Text.TITLE), Math.round(style.colors.get().textStyle.logicalEm * 44),
                    Math.round(style.colors.get().textStyle.logicalEm * 42)),
                    new SceneDialog.Content(header, body, footer, plane, this::close));
        }

        private SceneNode channelControls() {
            SceneNode controls = SceneAppearance.column(8).add(compare());
            controls.add(channelField(Text.HEX, null));
            SceneNode rgb = SceneLayouts.wrap(8);
            SceneNode hsv = SceneLayouts.wrap(8);
            SceneColorEditState.Channel[] channels = SceneColorEditState.Channel.values();
            Text[] names = {Text.RED, Text.GREEN, Text.BLUE, Text.HUE, Text.SATURATION, Text.VALUE};
            for (int i = 0; i < channels.length; i++) {
                SceneNode field = channelField(names[i], channels[i]).bind(NodeBinding.value(style.colors,
                        (node, palette) -> node.size(Size.fill(1).bounds(0,
                                Math.round(palette.textStyle.logicalEm * 5.3f)), Size.natural())));
                (i < 3 ? rgb : hsv).add(field);
            }
            controls.add(rgb).add(hsv);
            controls.add(style.action(() -> text(copy == null ? Text.SELECT_COPY : Text.COPY), null,
                    SceneCommand.of(() -> state.snapshot().get().valid(), () -> {
                        if (copy != null) copy.accept(SceneColorMath.hex(state.snapshot().get().rgb));
                        else {
                            if (page.runtime().focusRouter().navigateTo(page.runtime().captureMount(hexNode)))
                                hexEdit.select(0, hexEdit.text().get().length());
                        }
                    }), SceneAppearance.Role.OUTLINE));
            return controls;
        }

        private SceneNode compare() {
            SceneNode old = SceneAppearance.column(4).size(Size.fill(1), Size.natural())
                    .add(style.label(() -> text(Text.ORIGINAL), .85f, true))
                    .add(swatch(() -> SceneColorMath.parse(original.get())))
                    .add(style.label(() -> {
                        Integer rgb = SceneColorMath.parse(original.get());
                        return rgb == null ? text(Text.INVALID_ORIGINAL) : SceneColorMath.hex(rgb);
                    }, .85f, true));
            SceneNode current = SceneAppearance.column(4).size(Size.fill(1), Size.natural())
                    .add(style.label(() -> text(state.snapshot().get().valid() ? Text.CURRENT : Text.LAST_VALID), .85f, true))
                    .add(swatch(() -> state.snapshot().get().rgb))
                    .add(style.label(() -> SceneColorMath.hex(state.snapshot().get().rgb), .85f, true));
            return SceneAppearance.row(8).add(old).add(current);
        }

        private SceneNode channelField(Text label, SceneColorEditState.Channel channel) {
            ReadableSignal<String> value = channel == null ? () -> state.snapshot().get().hex
                    : () -> state.snapshot().get().text(channel);
            Consumer<String> edit = text -> {
                if (channel == null) state.editHex(text);
                else state.edit(channel, text);
                changed();
            };
            SceneEditState editing = new SceneEditState(page.domain(), value.get());
            SceneNode input = editor(value, edit, () -> true, () -> "", editing);
            if (channel == null) {
                hexEdit = editing;
                hexNode = input;
            }
            return SceneField.create(page, () -> theme.get(), () -> {
                SceneColorEditState.Snapshot snapshot = state.snapshot().get();
                boolean valid = channel == null ? snapshot.hexValid : snapshot.valid(channel);
                return new SceneField.Labels(text(label), "", valid ? ""
                        : text(channel == null ? Text.INVALID_HEX : Text.INVALID_CHANNEL));
            }, new SceneField.Content(style.field(input), input, null));
        }

        private SceneNode editor(ReadableSignal<String> value, Consumer<String> edit, ReadableSignal<Boolean> available,
                ReadableSignal<String> placeholder, SceneEditState provided) {
            SceneEditState editing = provided == null ? new SceneEditState(page.domain(), value.get()) : provided;
            Runnable synchronize = () -> {
                String next = Objects.requireNonNull(value.get(), "颜色字段草稿").replace("\r", "").replace("\n", "");
                // 来源是本地颜色会话的权威投影；通道联动和重开必须结束旧输入联系。
                // 同值保留选区、组字与历史，不能用仅在 inactive 时同步的外部基线入口。
                if (!next.equals(editing.text().get())) editing.reset(next);
            };
            page.domain().effect(style.scope, synchronize);
            return SceneTextField.create(page, editing, () -> style.colors.get().editorTheme(), () -> false, submission -> {
                if (!available.get() || !editing.accept(submission, submission.text)) return;
                try { edit.accept(submission.text); }
                finally { synchronize.run(); }
            }, SceneTextField.SubmitPolicy.INPUT, placeholder, false)
                    .bind(NodeBinding.value(available, SceneNode::enabled));
        }

        private SceneNode swatches(ReadableSignal<List<Integer>> source) {
            return SceneLayouts.wrap(6).bind(NodeBinding.repeat(() -> {
                LinkedHashSet<Integer> values = new LinkedHashSet<>(source.get());
                for (Integer value : values) {
                    if (value == null || value < 0 || value > 0xffffff)
                        throw new IllegalArgumentException("预设颜色须为 RGB");
                }
                return new ArrayList<>(values);
            }, value -> value, value -> SceneButton.createModern(page, () -> SceneColorMath.hex(value.get()),
                    swatch(value), style.colors, () -> {
                        state.rgb(value.get());
                        changed();
                    }, SceneAppearance.Role.OUTLINE, () -> state.snapshot().get().rgb == value.get())));
        }

        private SceneNode swatch(ReadableSignal<Integer> color) {
            return new SceneNode().bind(NodeBinding.value(style.colors, (node, palette) -> {
                int side = Math.round(palette.textStyle.logicalEm * 1.6f);
                node.size(Size.fixed(side), Size.fixed(side));
            })).bind(NodeBinding.value(() -> {
                Integer rgb = color.get();
                return rgb == null ? 0 : 0xff000000 | rgb;
            }, SceneNode::background));
        }
    }

    public static Labels defaultLabels() {
        return key -> {
            switch (key) {
                case OPEN: return "选择颜色";
                case TITLE: return "色相环与三角调色板";
                case HELP: return "外环调整色相；三角选择纯色、白与黑的混合。空格切换环/三角，方向键调整，Shift 加速。";
                case ORIGINAL: return "原色";
                case CURRENT: return "当前色";
                case INVALID_ORIGINAL: return "原文尚未有效";
                case LAST_VALID: return "上次有效色";
                case HEX: return "HEX";
                case RED: return "R";
                case GREEN: return "G";
                case BLUE: return "B";
                case HUE: return "H (°)";
                case SATURATION: return "S (%)";
                case VALUE: return "V (%)";
                case INVALID_HEX: return "请输入六位 HEX，可带 #。";
                case INVALID_CHANNEL: return "通道未完成或超出范围。RGB 为 0–255 整数，H 为 0–360，S/V 为 0–100。";
                case PRESETS: return "预设颜色";
                case RECENT: return "本次会话最近颜色";
                case CONFIRM: return "确认颜色";
                case CANCEL: return "取消";
                case COPY: return "复制 HEX";
                case SELECT_COPY: return "选择 HEX 以复制";
                default: throw new IllegalArgumentException("未知颜色文案");
            }
        };
    }
}
