package club.heiqi.uilib.ui.settings;

import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.reactive.Signal;
import club.heiqi.uilib.ui.scene.control.SceneAppearance;
import club.heiqi.uilib.ui.scene.control.SceneCommand;
import club.heiqi.uilib.ui.scene.control.SceneControlMetrics;
import club.heiqi.uilib.ui.scene.control.SceneControlSize;
import club.heiqi.uilib.ui.scene.control.SceneIconButton;
import club.heiqi.uilib.ui.scene.control.SceneNotice;
import club.heiqi.uilib.ui.scene.control.ScenePagination;
import club.heiqi.uilib.ui.scene.control.SceneTheme;
import club.heiqi.uilib.ui.scene.host.ScenePageContext;
import club.heiqi.uilib.ui.scene.layout.SceneLayouts;
import club.heiqi.uilib.ui.scene.layout.Size;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.runtime.NodeBinding;
import club.heiqi.uilib.ui.scene.semantics.SceneSemantics;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;

/**
 * 受控有序文本列表；业务持有完整草稿、校验和提交，组件只管理有限行视图与分页。
 * 组件内的明确编辑、增删和移动延续不透明条目身份；外部替换无业务键，明确重建投影，
 * 不凭文本或位置猜测同一条目。翻页退出的行视图沿正式重复绑定释放，不保留屏外编辑节点。
 */
public final class SettingsStringList {
    public enum Label {
        EMPTY,
        ADD,
        MOVE_UP,
        MOVE_DOWN,
        REMOVE,
        PREVIOUS_PAGE,
        NEXT_PAGE
    }

    /** 页索引从零开始，条目范围从一开始；空列表的首尾均为零，仍保留一个空页。 */
    public static final class PageInfo {
        public final int pageIndex, pageCount, totalItems, firstItem, lastItem;

        private PageInfo(int pageIndex, int totalItems, int pageSize) {
            this.pageIndex = pageIndex;
            this.totalItems = totalItems;
            pageCount = pages(totalItems, pageSize);
            int start = pageIndex * pageSize;
            firstItem = totalItems == 0 ? 0 : start + 1;
            lastItem = start + Math.min(pageSize, totalItems - start);
        }
    }

    private final ScenePageContext context;
    private final ReadableSignal<List<String>> values;
    private final Consumer<List<String>> change;
    private final Signal<List<Entry>> entries;
    private final Signal<Integer> page;
    private final Signal<Boolean> publishing;
    private List<String> observed;
    private ReadableSignal<SceneTheme> theme;
    private ReadableSignal<String> title = () -> "", error = () -> "";
    private ReadableSignal<Boolean> canBrowse = () -> true, canEdit = () -> true;
    private IntFunction<String> rowError = index -> "";
    private Function<Label, String> labels = SettingsStringList::defaultLabel;
    private Function<PageInfo, String> summary = info -> "第 " + (info.pageIndex + 1) + " / "
            + info.pageCount + " 页 · " + info.firstItem + "–" + info.lastItem + " / " + info.totalItems + " 项";
    private int pageSize = 12;
    private boolean editable = true;
    private SceneNode root;
    private Proposal pending;

    public SettingsStringList(ScenePageContext context, ReadableSignal<List<String>> values,
            Consumer<List<String>> change) {
        this.context = Objects.requireNonNull(context, "context");
        context.domain().checkWrite();
        this.values = Objects.requireNonNull(values, "values");
        this.change = Objects.requireNonNull(change, "change");
        theme = context.theme();
        observed = snapshot(values.get());
        entries = context.domain().signal(project(observed));
        page = context.domain().signal(0);
        publishing = context.domain().signal(false);
    }

    public SettingsStringList title(ReadableSignal<String> value) {
        configure();
        title = Objects.requireNonNull(value, "title");
        return this;
    }

    public SettingsStringList theme(ReadableSignal<SceneTheme> value) {
        configure();
        theme = Objects.requireNonNull(value, "theme");
        return this;
    }

    /** false 使用可选择复制的只读字段；动态编辑资格由 availability 提供。 */
    public SettingsStringList editable(boolean value) {
        configure();
        editable = value;
        return this;
    }

    public SettingsStringList availability(ReadableSignal<Boolean> browse, ReadableSignal<Boolean> edit) {
        configure();
        canBrowse = Objects.requireNonNull(browse, "canBrowse");
        canEdit = Objects.requireNonNull(edit, "canEdit");
        return this;
    }

    /** index 为当前完整列表中的零起始位置；错误路径的解释仍属业务。 */
    public SettingsStringList rowError(IntFunction<String> value) {
        configure();
        rowError = Objects.requireNonNull(value, "rowError");
        return this;
    }

    public SettingsStringList error(ReadableSignal<String> value) {
        configure();
        error = Objects.requireNonNull(value, "error");
        return this;
    }

    /** 每条文案在追踪上下文中求值，可直接读取调用方语言信号。 */
    public SettingsStringList labels(Function<Label, String> value) {
        configure();
        labels = Objects.requireNonNull(value, "labels");
        return this;
    }

    public SettingsStringList summary(Function<PageInfo, String> value) {
        configure();
        summary = Objects.requireNonNull(value, "summary");
        return this;
    }

    public SettingsStringList pageSize(int value) {
        configure();
        if (value <= 0) {
            throw new IllegalArgumentException("每页条目数必须为正");
        }
        pageSize = value;
        page.set(Math.min(page.get(), pages(entries.get().size(), pageSize) - 1));
        return this;
    }

    public PageInfo pageInfo() {
        context.domain().checkAccess();
        return new PageInfo(page.get(), entries.get().size(), pageSize);
    }

    /** 递交追加意图；业务接受后复用原事务显示新条目所在页。 */
    public void append(String value) {
        context.domain().checkWrite();
        Objects.requireNonNull(value, "列表条目");
        if (!canChange() || root != null && (root.destroyed() || root.retired())) {
            return;
        }
        synchronizeFromSource();
        List<Entry> next = new ArrayList<>(entries.get());
        next.add(new Entry(value, next.size()));
        List<String> candidate = new ArrayList<>(observed);
        candidate.add(value);
        publish(next, candidate, (next.size() - 1) / pageSize);
    }

    /** 只发布翻页意图，不建立另一套焦点或显露协调者。 */
    public boolean reveal(int index) {
        context.domain().checkWrite();
        if (publishing.get()) {
            return false;
        }
        if (root != null && (root.destroyed() || root.retired())) {
            return false;
        }
        if (index < 0 || index >= entries.get().size()) {
            return false;
        }
        page.set(index / pageSize);
        return true;
    }

    /** 同一组件只创建一棵逻辑树，所有配置须在首次创建前完成。 */
    public SceneNode create() {
        context.domain().checkWrite();
        if (root != null) {
            if (root.destroyed() || root.retired()) {
                throw new IllegalStateException("文本列表已结束");
            }
            return root;
        }
        SceneAppearance style = new SceneAppearance(context, theme);
        SettingsFields fields = new SettingsFields(context, theme);
        ReadableSignal<Integer> gap = () -> style.colors.get().source.metrics(SceneControlMetrics.Kind.FIELD).gap;
        ReadableSignal<SceneTheme> iconTheme = context.domain().computed(style.scope,
                () -> theme.get().withControlSize(SceneControlSize.SMALL));
        root = SceneAppearance.column(0).size(Size.fill(1), Size.natural())
                .bind(NodeBinding.value(gap, SceneNode::gap))
                .bind(NodeBinding.semantics(() -> SceneSemantics.builder(SceneSemantics.Role.GROUP)
                        .name(title.get()).count(entries.get().size()).build()))
                .own(style.scope);
        root.add(style.label(title, 1, false)
                .bind(NodeBinding.value(() -> !title.get().isEmpty(), SceneNode::visible)));
        root.add(SceneNotice.create(context, theme, () -> entries.get().isEmpty()
                ? new SceneNotice.Message(SceneNotice.Kind.EMPTY, label(Label.EMPTY), "") : null));
        root.add(SceneAppearance.column(0).bind(NodeBinding.value(gap, SceneNode::gap))
                .bind(NodeBinding.repeat(this::visibleEntries, entry -> entry,
                        item -> row(item.get(), fields, iconTheme, gap))));
        SceneNode pagination = ScenePagination.create(context, theme, () -> summary.apply(pageInfo()),
                () -> label(Label.PREVIOUS_PAGE),
                SceneCommand.of(() -> canBrowse.get() && !publishing.get() && page.get() > 0,
                        () -> page.set(page.get() - 1)),
                () -> label(Label.NEXT_PAGE),
                SceneCommand.of(() -> canBrowse.get() && !publishing.get() && page.get() < pageInfo().pageCount - 1,
                        () -> page.set(page.get() + 1)));
        if (editable) {
            SceneNode actions = SceneLayouts.wrap(gap).size(Size.natural(), Size.natural())
                    .add(style.action(() -> label(Label.ADD), null, SceneCommand.of(this::canChange, this::add),
                            SceneAppearance.Role.OUTLINE));
            root.add(SceneLayouts.split(pagination, actions, () -> splitOptions(gap.get())));
        } else {
            root.add(pagination);
        }
        root.add(style.error(error));
        context.domain().effect(style.scope, this::synchronizeFromSource);
        return root;
    }

    private SceneNode row(Entry entry, SettingsFields fields, ReadableSignal<SceneTheme> iconTheme,
            ReadableSignal<Integer> gap) {
        ReadableSignal<String> name = () -> String.valueOf(entry.index.get() + 1);
        ReadableSignal<String> issue = () -> {
            int index = indexOf(entry);
            return index < 0 ? "" : rowError.apply(index);
        };
        if (!editable) {
            return fields.readOnlyText(name, () -> "", entry.value, canBrowse, issue);
        }
        SceneNode editor = fields.text(name, () -> "", entry.value, value -> edit(entry, value),
                this::canChange, issue);
        SceneNode actions = SceneLayouts.wrap(gap).size(Size.natural(), Size.natural());
        actions.add(SceneIconButton.create(context, SceneIconButton.Symbol.CHEVRON_UP,
                () -> label(Label.MOVE_UP), iconTheme,
                SceneCommand.of(() -> canChange() && indexOf(entry) > 0, () -> move(entry, -1))));
        actions.add(SceneIconButton.create(context, SceneIconButton.Symbol.CHEVRON_DOWN,
                () -> label(Label.MOVE_DOWN), iconTheme,
                SceneCommand.of(() -> canChange() && indexOf(entry) >= 0
                        && indexOf(entry) < entries.get().size() - 1, () -> move(entry, 1))));
        actions.add(SceneIconButton.create(context, SceneIconButton.Symbol.CLOSE,
                () -> label(Label.REMOVE), iconTheme,
                SceneCommand.of(() -> canChange() && indexOf(entry) >= 0, () -> remove(entry))));
        return SceneLayouts.split(editor, actions, () -> splitOptions(gap.get()));
    }

    private SceneLayouts.SplitOptions splitOptions(int gap) {
        return new SceneLayouts.SplitOptions(Math.round(theme.get().textStyle.logicalEm * 12), gap);
    }

    private List<Entry> visibleEntries() {
        List<Entry> all = entries.get();
        int start = page.get() * pageSize;
        return all.subList(start, start + Math.min(pageSize, all.size() - start));
    }

    private boolean canChange() {
        return editable && canBrowse.get() && canEdit.get() && !publishing.get();
    }

    private void edit(Entry entry, String value) {
        int index = indexOf(entry);
        if (!canChange() || index < 0) {
            return;
        }
        List<String> candidate = new ArrayList<>(observed);
        candidate.set(index, value);
        publish(entries.get(), candidate, page.get());
    }

    private void add() {
        append("");
    }

    private void remove(Entry entry) {
        int index = indexOf(entry);
        if (index < 0) {
            return;
        }
        List<Entry> next = new ArrayList<>(entries.get());
        next.remove(index);
        List<String> candidate = new ArrayList<>(observed);
        candidate.remove(index);
        publish(next, candidate, Math.min(page.get(), pages(next.size(), pageSize) - 1));
    }

    private void move(Entry entry, int direction) {
        int index = indexOf(entry);
        int target = index + direction;
        if (index < 0 || target < 0 || target >= entries.get().size()) {
            return;
        }
        List<Entry> next = new ArrayList<>(entries.get());
        Collections.swap(next, index, target);
        List<String> candidate = new ArrayList<>(observed);
        Collections.swap(candidate, index, target);
        publish(next, candidate, target / pageSize);
    }

    private int indexOf(Entry entry) {
        int index = entry.index.get();
        List<Entry> all = entries.get();
        return index >= 0 && index < all.size() && all.get(index) == entry ? index : -1;
    }

    private void publish(List<Entry> next, List<String> candidate, int nextPage) {
        if (!canChange()) {
            return;
        }
        pending = new Proposal(Collections.unmodifiableList(new ArrayList<>(next)), snapshot(candidate), nextPage);
        // 同步递交期间拒绝重入编辑，防止新意图从尚未完成的旧投影派生候选。
        publishing.set(true);
        try {
            change.accept(pending.values);
        } finally {
            try {
                // 拒绝未必产生 Signal 失效；回调结束后立即重读权威来源，不能等待 Effect。
                synchronizeFromSource();
            } finally {
                pending = null;
                publishing.set(false);
            }
        }
    }

    private void synchronizeFromSource() {
        List<String> incoming = snapshot(values.get());
        if (pending != null && pending.values.equals(incoming)) {
            if (!pending.applied) {
                pending.applied = true;
                apply(pending.entries, incoming, pending.page);
            }
        } else if (!observed.equals(incoming)) {
            apply(project(incoming), incoming, page.get());
        }
    }

    private void apply(List<Entry> next, List<String> incoming, int nextPage) {
        observed = incoming;
        context.domain().batch(() -> {
            for (int index = 0; index < next.size(); index++) {
                Entry entry = next.get(index);
                entry.index.set(index);
                entry.value.set(incoming.get(index));
            }
            page.set(Math.min(nextPage, pages(next.size(), pageSize) - 1));
            entries.set(next);
        });
    }

    private List<Entry> project(List<String> source) {
        List<Entry> result = new ArrayList<>();
        for (int index = 0; index < source.size(); index++) {
            result.add(new Entry(source.get(index), index));
        }
        return Collections.unmodifiableList(result);
    }

    private static List<String> snapshot(List<String> source) {
        List<String> result = new ArrayList<>(Objects.requireNonNull(source, "列表值"));
        for (String value : result) {
            Objects.requireNonNull(value, "列表条目");
        }
        return Collections.unmodifiableList(result);
    }

    private static int pages(int total, int pageSize) {
        return total == 0 ? 1 : (total - 1) / pageSize + 1;
    }

    private String label(Label value) {
        return Objects.requireNonNull(labels.apply(value), "列表文案");
    }

    private void configure() {
        context.domain().checkWrite();
        if (root != null) {
            throw new IllegalStateException("文本列表须在创建前完成配置");
        }
    }

    private static String defaultLabel(Label label) {
        switch (label) {
            case EMPTY:
                return "暂无条目";
            case ADD:
                return "添加条目";
            case MOVE_UP:
                return "上移";
            case MOVE_DOWN:
                return "下移";
            case REMOVE:
                return "移除";
            case PREVIOUS_PAGE:
                return "上一页";
            case NEXT_PAGE:
                return "下一页";
            default:
                throw new AssertionError(label);
        }
    }

    private final class Entry {
        final Signal<String> value;
        final Signal<Integer> index;

        Entry(String value, int index) {
            this.value = context.domain().signal(value);
            this.index = context.domain().signal(index);
        }
    }

    private final class Proposal {
        final List<Entry> entries;
        final List<String> values;
        final int page;
        boolean applied;

        Proposal(List<Entry> entries, List<String> values, int page) {
            this.entries = entries;
            this.values = values;
            this.page = page;
        }
    }
}
