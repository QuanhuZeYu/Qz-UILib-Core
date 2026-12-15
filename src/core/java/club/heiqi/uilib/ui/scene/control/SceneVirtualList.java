package club.heiqi.uilib.ui.scene.control;

import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.scene.host.ScenePageContext;
import club.heiqi.uilib.ui.scene.layout.Size;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/** 有序展示数据的有限行视图；整行参与资格用工厂外的Computed数据投影表达。
 * 独立草稿归调用方，每行业务键固定，视图结束时释放节点绑定。
 * 合同见 specs/scene/2026-10-18-uilib-virtual-collection-spec.md。 */
public final class SceneVirtualList<T, K> {
    public static final class Options {
        final int estimate, overscan;
        final SceneGrid.Policy grid;

        public Options() {
            this(0, -1, null);
        }

        private Options(int estimate, int overscan, SceneGrid.Policy grid) {
            this.estimate = estimate;
            this.overscan = overscan;
            this.grid = grid;
        }

        /** 按视口正文分列，末行沿用完整列槽。条目仍直接挂在集合下，换行不更换键或焦点。
         * 视口不足一列时使用全部正文宽度；筛选由数据源表达，隐藏已挂载项不改变其余键的列序。 */
        public Options grid(SceneGrid.Policy policy) {
            return new Options(estimate, overscan, Objects.requireNonNull(policy, "网格策略"));
        }

        public Options estimatedRowHeight(int pixels) {
            if (pixels <= 0) throw new IllegalArgumentException("估算行高须为正");
            return new Options(pixels, overscan, grid);
        }
        public Options overscan(int pixels) {
            if (pixels < 0) throw new IllegalArgumentException("预取距离不能为负");
            return new Options(estimate, pixels, grid);
        }
    }

    private final VirtualCollectionController<T, K> controller;
    private final SceneNode node;
    private final SceneScrollViewport viewport;

    private SceneVirtualList(ScenePageContext page, ReadableSignal<List<T>> items, Function<T, K> key,
            Function<ReadableSignal<T>, SceneNode> declaration, ReadableSignal<Options> options, ReadableSignal<?> measurementCondition,
            ReadableSignal<SceneControlMetrics> metrics) {
        controller = new VirtualCollectionController<>(page, items, key, declaration, options, measurementCondition, metrics);
        node = new SceneNode().size(Size.fill(1), Size.fill(1)).clip(true).scrollable(true).control(controller);
        controller.attach(node);
        viewport = SceneScrollViewport.of(page, node, SceneNode.Axis.COLUMN);
    }

    public static <T, K> SceneVirtualList<T, K> create(ScenePageContext page, ReadableSignal<List<T>> items,
            Function<T, K> key, Function<ReadableSignal<T>, SceneNode> declaration) {
        return create(page, items, key, declaration, () -> new Options());
    }

    public static <T, K> SceneVirtualList<T, K> create(ScenePageContext page, ReadableSignal<List<T>> items,
            Function<T, K> key, Function<ReadableSignal<T>, SceneNode> declaration, ReadableSignal<Options> options) {
        Objects.requireNonNull(page, "page").domain().checkWrite();
        return new SceneVirtualList<>(page, Objects.requireNonNull(items, "items"), Objects.requireNonNull(key, "key"),
                Objects.requireNonNull(declaration, "declaration"), Objects.requireNonNull(options, "options"), () -> null,
                () -> page.theme().get().metrics(SceneControlMetrics.Kind.VIRTUAL));
    }

    /** 为复合数据视图追加高度失效条件，公开入口沿用原默认条件。 */
    static <T, K> SceneVirtualList<T, K> measured(ScenePageContext page, ReadableSignal<List<T>> items, Function<T, K> key,
            Function<ReadableSignal<T>, SceneNode> declaration, ReadableSignal<Options> options, ReadableSignal<?> measurementCondition) {
        return measured(page, items, key, declaration, options, measurementCondition,
                () -> page.theme().get().metrics(SceneControlMetrics.Kind.VIRTUAL));
    }

    /** 按所属复合控件的当前角色估算与失效高度，业务行使用自身声明的主题。 */
    static <T, K> SceneVirtualList<T, K> measured(ScenePageContext page, ReadableSignal<List<T>> items, Function<T, K> key,
            Function<ReadableSignal<T>, SceneNode> declaration, ReadableSignal<Options> options, ReadableSignal<?> measurementCondition,
            ReadableSignal<SceneControlMetrics> metrics) {
        return new SceneVirtualList<>(page, items, key, declaration, options, measurementCondition, metrics);
    }

    /** 所属数据视图声明自己的语义角色；普通公开集合仍使用LIST和LIST_ITEM。 */
    void semanticRoles(club.heiqi.uilib.ui.scene.semantics.SceneSemantics.Role collection, club.heiqi.uilib.ui.scene.semantics.SceneSemantics.Role item) {
        controller.semanticRoles(collection, item);
    }
    int logicalPosition(K key) { return controller.logicalPosition(key); }
    int logicalCount() { return controller.logicalCount(); }

    public SceneNode node() { return node; }
    public SceneScrollViewport viewport() { return viewport; }

    /** 请求显露稳定键对应行，当前焦点保持；目标已退出时返回 false。 */
    public boolean reveal(K key) { return controller.request(key, false); }

    /** 准备该行并请求其首个合法焦点，最终选择仍归唯一焦点路由。 */
    public boolean focus(K key) { return controller.request(key, true); }

    /** 所属表格在显示后交接原焦点意图，保持请求先后顺序。 */
    boolean continueFocus(K key, club.heiqi.uilib.ui.scene.runtime.SceneFocusRouter.IntentHandle intent) {
        return controller.continueFocus(key, intent);
    }

    /** 所属复合视图从目标行选择主目标，公开 focus 继续选择首个合法后代。 */
    boolean focus(K key, Function<SceneNode, SceneNode> target) { return controller.request(key, true, target); }

    /** 弹出复合内容按明确起点准备并显露，普通初始遍历仍保留原条件。 */
    club.heiqi.uilib.ui.scene.input.SceneFocusTraversal.Cursor beginAt(K key, boolean backward) { return controller.beginAt(key, backward); }
    club.heiqi.uilib.ui.scene.input.SceneFocusTraversal.Cursor beginAt(K key, boolean backward, boolean reveal) { return controller.beginAt(key, backward, reveal); }
}
