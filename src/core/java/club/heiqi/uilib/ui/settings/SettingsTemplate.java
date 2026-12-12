package club.heiqi.uilib.ui.settings;

import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.scene.control.*;
import club.heiqi.uilib.ui.scene.host.ScenePage;
import club.heiqi.uilib.ui.scene.host.ScenePageContext;
import club.heiqi.uilib.ui.scene.layout.Size;
import club.heiqi.uilib.ui.scene.layout.SceneLayouts;
import club.heiqi.uilib.ui.scene.motion.ScrollMotionOptions;
import club.heiqi.uilib.ui.scene.text.FontStyle;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.runtime.NodeBinding;
import club.heiqi.uilib.ui.scene.semantics.SceneSemantics;
import java.util.*;
import java.util.function.Function;

/** 组合文档式设置区域与操作，参见 specs/config/uilib-settings-template-spec.md。 */
public final class SettingsTemplate implements ScenePage {
    private final ReadableSignal<String> title;
    private ReadableSignal<String> description = () -> "", notice = () -> "";
    private ReadableSignal<String> closeLabel = () -> "关闭", sectionLabel = () -> "设置分类";
    private Runnable close = () -> {};
    private final List<Section> sections = new ArrayList<>();
    private final List<Action> actions = new ArrayList<>();
    private final List<HeaderAction> headerActions = new ArrayList<>();
    private ReadableSignal<SceneTheme> theme;
    private Function<ScenePageContext, SceneNode> feedback, aside;
    private SettingsNavigation navigation;

    public SettingsTemplate(ReadableSignal<String> title) {
        this.title = Objects.requireNonNull(title, "title");
    }

    public SettingsTemplate description(ReadableSignal<String> value) {
        description = Objects.requireNonNull(value, "description"); return this;
    }

    public SettingsTemplate section(String id, ReadableSignal<String> title,
            Function<ScenePageContext, SceneNode> content) {
        return section(id, title, () -> "", SceneIconButton.Symbol.SLIDERS, content);
    }

    /** 完整主题同时服务外壳、导航与弹层；页面仍持有预览或发布策略。 */
    public SettingsTemplate theme(ReadableSignal<SceneTheme> value) {
        theme = Objects.requireNonNull(value, "theme"); return this;
    }

    /** 分类按钮、搜索结果和错误定位共用同一导航状态。 */
    public SettingsTemplate navigation(SettingsNavigation value) {
        navigation = Objects.requireNonNull(value, "navigation");
        return this;
    }

    /** 分类元数据表达当前内容层级，草稿与提交策略由业务模型维护。 */
    public SettingsTemplate section(String id, ReadableSignal<String> title,
            ReadableSignal<String> description, SceneIconButton.Symbol icon,
            Function<ScenePageContext, SceneNode> content) {
        return section(id, title, description, icon, () -> "", content);
    }

    /** 导航附注来自业务；动作名称和分类标题仍保留原可读身份。 */
    public SettingsTemplate section(String id, ReadableSignal<String> title,
            ReadableSignal<String> description, SceneIconButton.Symbol icon, ReadableSignal<String> annotation,
            Function<ScenePageContext, SceneNode> content) {
        Objects.requireNonNull(id, "id");
        for (Section section : sections)
            if (section.id.equals(id)) throw new IllegalArgumentException("重复设置分类：" + id);
        sections.add(new Section(id, Objects.requireNonNull(title, "title"),
                Objects.requireNonNull(description, "description"), Objects.requireNonNull(icon, "icon"),
                Objects.requireNonNull(annotation, "annotation"), Objects.requireNonNull(content, "content")));
        return this;
    }

    public SettingsTemplate action(ReadableSignal<String> label, SceneCommand command, boolean primary) {
        actions.add(new Action(Objects.requireNonNull(label, "label"),
                Objects.requireNonNull(command, "command"), primary));
        return this;
    }

    /** 页头附加动作与底部操作共用命令声明。 */
    public SettingsTemplate headerAction(ReadableSignal<String> label, SceneIconButton.Symbol icon, SceneCommand command) {
        headerActions.add(new HeaderAction(Objects.requireNonNull(label, "label"),
                Objects.requireNonNull(icon, "icon"), Objects.requireNonNull(command, "command")));
        return this;
    }

    /** 业务状态和可交互反馈进入模板操作区，低窗沿同一正式端口滚动。 */
    public SettingsTemplate feedback(Function<ScenePageContext, SceneNode> content) {
        feedback = Objects.requireNonNull(content, "feedback"); return this;
    }

    /** 宽屏辅助说明沿模板正文排列；可见性仍由调用方声明。 */
    public SettingsTemplate aside(Function<ScenePageContext, SceneNode> content) {
        aside = Objects.requireNonNull(content, "aside"); return this;
    }

    public SettingsTemplate notice(ReadableSignal<String> value) {
        notice = Objects.requireNonNull(value, "notice"); return this;
    }

    /** 宿主可传正式 localization 的派生文案；同一来源服务可见标签及语义说明。 */
    public SettingsTemplate labels(ReadableSignal<String> closeLabel, ReadableSignal<String> sectionLabel) {
        this.closeLabel = Objects.requireNonNull(closeLabel, "closeLabel");
        this.sectionLabel = Objects.requireNonNull(sectionLabel, "sectionLabel");
        return this;
    }

    public SettingsTemplate onClose(Runnable action) {
        close = Objects.requireNonNull(action, "onClose"); return this;
    }

    @Override public void build(ScenePageContext context) { context.mountOwned(create(context)); }

    public SceneNode create(ScenePageContext context) {
        Objects.requireNonNull(context, "context").domain().checkWrite();
        SceneAppearance ui = new SceneAppearance(context, theme == null ? context.theme() : theme);
        SettingsMotion motion = new SettingsMotion(ui.colors);
        ReadableSignal<SceneTheme> editorTheme = () -> ui.colors.get().editorTheme();
        ReadableSignal<SettingsLayout.Metrics> metrics = context.domain().computed(ui.scope, () ->
                new SettingsLayout.Metrics(ui.colors.get(), context.viewportWidth().get(), context.viewportHeight().get()));
        ReadableSignal<Integer> gap = () -> metrics.get().gap;
        ReadableSignal<Boolean> compact = () -> metrics.get().compact;
        SettingsNavigation navigator = navigation == null ? new SettingsNavigation(context.domain()) : navigation;
        List<String> sectionIds = new ArrayList<>();
        for (Section section : sections) {
            sectionIds.add(section.id);
        }
        navigator.initialize(context, sectionIds);
        ReadableSignal<String> selected = navigator.selected();
        ReadableSignal<Integer> gutter = () -> metrics.get().gutter;
        ReadableSignal<Section> sectionInfo = context.domain().computed(ui.scope, () -> current(selected.get()));
        SceneNode content = column(() -> metrics.get().sectionGap, 1)
                .add(sectionHeader(ui, sectionInfo, metrics));
        SceneScrollArea.Area scrolling = SceneScrollArea.create(context, inset(content, gutter),
                () -> new SceneScrollArea.Options().autoHide(false)
                        .motion(new ScrollMotionOptions(motion.spatial.get()).maximumDisplacement(24))
                        .colors(0, ui.colors.get().border, ui.colors.get().muted), editorTheme);
        SceneNode viewport = scrolling.viewport(SceneNode.Axis.COLUMN);
        java.util.function.Consumer<String> navigate = navigator::select;
        SceneNode rail = motion.scroll(column(() -> gap.get() / 2, 1).size(Size.fill(1), Size.fill(1)).clip(true).scrollable(true))
                .bind(NodeBinding.value(compact, (n, value) -> n.visible(!value)));
        List<SceneSelect.Option<String>> options = new ArrayList<>();
        Map<String, SceneNode> panels = new LinkedHashMap<>();
        // 面板只构造一次；分类动效只结束输入资格，外部草稿及原编辑身份持续保留。
        for (Section section : sections) {
            ReadableSignal<Boolean> active = () -> selected.get().equals(section.id);
            SceneNode entry = navigationEntry(ui, section, active, gap);
            rail.add(ui.action(section.title, entry, () -> navigate.accept(section.id), SceneAppearance.Role.ENTRY, active)
                    .size(Size.fill(1), Size.natural()));
            options.add(new SceneSelect.Option<>(section.id, section::navigationTitle));
            SceneNode panel = column(gap, 3)
                    .add(Objects.requireNonNull(section.content.apply(context), "分类内容"));
            panels.put(section.id, panel);
            content.add(motion.reveal(panel, active));
        }
        SceneNode selector = SceneSelect.create(context, () -> options, selected, navigate, sectionLabel, () -> ui.colors.get().source, false)
                .size(Size.fill(1), Size.natural());
        SceneNode compactNavigation = inset(ui.field(selector), gutter)
                .bind(NodeBinding.value(compact, SceneNode::visible));
        SceneNode navigation = column(gap, 0).add(rail).add(compactNavigation)
                .bind(NodeBinding.value(compact,
                        (n, value) -> n.size(Size.fill(1), value ? Size.natural() : Size.fill(1))));
        SceneNode brand = SceneAppearance.row(0).bind(NodeBinding.value(gap, SceneNode::gap))
                .add(ui.icon(SceneIconButton.Symbol.SLIDERS)
                        .bind(NodeBinding.value(compact, (node, value) -> node.visible(!value))))
                .add(heading(ui, title, 1.125f, 600).size(Size.fill(1), Size.natural()));
        SceneNode header = SceneAppearance.row(0).bind(NodeBinding.value(gap, SceneNode::gap)).add(brand);
        for (HeaderAction action : headerActions) {
            header.add(ui.action(action.label, action.icon, action.command, SceneAppearance.Role.GHOST));
        }
        header.add(ui.action(closeLabel, SceneIconButton.Symbol.CLOSE, () -> close.run(), SceneAppearance.Role.GHOST));
        SceneNode toolbar = column(gap, 1)
                .add(inset(header, () -> compact.get() ? gutter.get() : 0))
                .add(ui.line().bind(NodeBinding.value(compact, (node, value) -> node.visible(!value))));
        SceneNode buttons = SceneLayouts.wrap(gap).size(Size.natural(), Size.natural());
        // 只安排视觉主次；各按钮仍执行业务提供的同一 SceneCommand。
        for (boolean primary : new boolean[] {false, true})
            for (Action action : actions) if (action.primary == primary)
                buttons.add(ui.action(action.label, null, action.command,
                        primary ? SceneAppearance.Role.PRIMARY : SceneAppearance.Role.OUTLINE));
        SceneNode status = column(gap, 1);
        if (feedback != null) status.add(Objects.requireNonNull(feedback.apply(context), "操作反馈"));
        status.add(motion.reveal(ui.label(notice, .875f, true), () -> !notice.get().isEmpty()));
        SceneNode operations = SceneLayouts.split(status, buttons,
                () -> new SceneLayouts.SplitOptions(Math.round(ui.colors.get().textStyle.logicalEm * 9), metrics.get().sectionGap));
        SceneNode footer = column(gap, 0)
                .add(inset(column(() -> metrics.get().sectionGap, 1).add(ui.line()).add(operations), gutter))
                .clip(true).scrollable(true);
        SceneNode supplement = aside == null ? null : Objects.requireNonNull(aside.apply(context), "辅助说明");
        return SettingsLayout.template(metrics, toolbar, navigation, scrolling.node(), footer, supplement)
                .bind(navigator.bind(SceneScrollViewport.of(context, viewport), panels))
                .bind(NodeBinding.value(ui.colors, (n, palette) -> n.background(palette.background)))
                .onEscape(() -> {
                    close.run();
                    return true;
                })
                .own(ui.scope);
    }

    private static SceneNode navigationEntry(SceneAppearance ui, Section section,
            ReadableSignal<Boolean> active, ReadableSignal<Integer> gap) {
        SceneNode name = ui.ellipsis(section.title, .9375f, false)
                .size(Size.fill(1), Size.natural())
                .bind(NodeBinding.semantics(() -> SceneSemantics.builder().name(section.navigationTitle()).build()))
                .bind(NodeBinding.value(() -> {
                    SceneAppearance.Palette p = ui.colors.get();
                    boolean chosen = active.get();
                    return p.textStyle.withEm(p.textStyle.logicalEm * .9375f)
                            .withColor(chosen ? p.text : p.accent)
                            .withFontStyle(new FontStyle(chosen ? 600 : 400, p.textStyle.fontStyle.posture));
                }, SceneNode::style));
        SceneNode note = ui.label(section.annotation, .8f, true)
                .bind(NodeBinding.semantics(() -> SceneSemantics.builder().excluded(true).build()))
                .bind(NodeBinding.value(() -> !section.annotation.get().isEmpty(), SceneNode::visible));
        return SceneAppearance.row(0)
                .bind(NodeBinding.value(gap, SceneNode::gap))
                .add(ui.icon(section.icon))
                .add(name)
                .add(note);
    }

    /** 宽屏显示章节标题，窄屏由分类选择器承担。说明随正文滚动，避免长文案挤掉编辑区域。 */
    private SceneNode sectionHeader(SceneAppearance ui, ReadableSignal<Section> section,
            ReadableSignal<SettingsLayout.Metrics> metrics) {
        ReadableSignal<String> name = () -> section.get() == null ? "" : section.get().title.get();
        ReadableSignal<String> help = () -> {
            Section active = section.get();
            String text = active == null ? "" : active.description.get();
            return text.isEmpty() ? description.get() : text;
        };
        ReadableSignal<Boolean> showTitle = () -> !metrics.get().compact && !name.get().isEmpty();
        ReadableSignal<Boolean> showHelp = () -> !metrics.get().shortWindow && !help.get().isEmpty();
        SceneNode intro = SceneAppearance.column(0)
                .bind(NodeBinding.value(() -> metrics.get().gap / 2, SceneNode::gap))
                .add(heading(ui, name, 1.5f, 600).bind(NodeBinding.value(showTitle, SceneNode::visible)))
                .add(ui.label(help, .875f, true).bind(NodeBinding.value(showHelp, SceneNode::visible)));
        return column(() -> metrics.get().sectionGap, 1)
                .add(intro)
                .add(ui.line().bind(NodeBinding.value(showTitle, SceneNode::visible)))
                .bind(NodeBinding.value(() -> showTitle.get() || showHelp.get(), SceneNode::visible));
    }

    private Section current(String id) {
        for (Section section : sections) if (section.id.equals(id)) return section;
        return null;
    }

    /** 两侧共用留白，尾侧包含覆盖式滚动条的宽度；标题、字段和操作仍沿普通布局对齐。 */
    private static SceneNode inset(SceneNode content, ReadableSignal<Integer> gutter) {
        SceneNode leading = new SceneNode().bind(NodeBinding.value(gutter,
                (node, value) -> node.size(Size.fixed(value), Size.fixed(0))));
        SceneNode trailing = new SceneNode().bind(NodeBinding.value(gutter,
                (node, value) -> node.size(Size.fixed(value), Size.fixed(0))));
        return SceneAppearance.row(0).add(leading).add(content).add(trailing);
    }

    private static SceneNode column(ReadableSignal<Integer> gap, int units) {
        return SceneAppearance.column(0).bind(NodeBinding.value(() -> gap.get() * units, SceneNode::gap));
    }

    private static SceneNode heading(SceneAppearance ui, ReadableSignal<String> title, float scale, int weight) {
        return ui.label(title, scale, false).bind(NodeBinding.value(ui.colors, (node, palette) -> node.style(
                palette.textStyle.withEm(palette.textStyle.logicalEm * scale).withColor(palette.text)
                        .withFontStyle(new FontStyle(weight, FontStyle.Posture.NORMAL)))));
    }

    private static final class Section {
        final String id;
        final ReadableSignal<String> title, description, annotation;
        final SceneIconButton.Symbol icon;
        final Function<ScenePageContext, SceneNode> content;
        Section(String id, ReadableSignal<String> title, ReadableSignal<String> description,
                SceneIconButton.Symbol icon, ReadableSignal<String> annotation, Function<ScenePageContext, SceneNode> content) {
            this.id = id; this.title = title; this.description = description; this.icon = icon;
            this.annotation = annotation; this.content = content;
        }
        String navigationTitle() {
            String note = annotation.get();
            return title.get() + (note.isEmpty() ? "" : " · " + note);
        }
    }

    private static final class HeaderAction {
        final ReadableSignal<String> label;
        final SceneIconButton.Symbol icon;
        final SceneCommand command;
        HeaderAction(ReadableSignal<String> label, SceneIconButton.Symbol icon, SceneCommand command) {
            this.label = label; this.icon = icon; this.command = command;
        }
    }

    private static final class Action {
        final ReadableSignal<String> label;
        final SceneCommand command;
        final boolean primary;
        Action(ReadableSignal<String> label, SceneCommand command, boolean primary) {
            this.label = label; this.command = command; this.primary = primary;
        }
    }
}
