package club.heiqi.uilib.ui.scene.control;

import club.heiqi.uilib.ui.reactive.Observation;
import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.reactive.Signal;
import club.heiqi.uilib.ui.scene.geometry.SceneTransform;
import club.heiqi.uilib.ui.scene.host.ScenePageContext;
import club.heiqi.uilib.ui.scene.input.SceneFocusTraversal;
import club.heiqi.uilib.ui.scene.input.SceneFocusTraversal.Result;
import club.heiqi.uilib.ui.scene.input.SceneNavigationEvent;
import club.heiqi.uilib.ui.scene.layout.ChildPlacements;
import club.heiqi.uilib.ui.scene.layout.Constraints;
import club.heiqi.uilib.ui.scene.layout.LayoutBox;
import club.heiqi.uilib.ui.scene.layout.MeasuredSize;
import club.heiqi.uilib.ui.scene.layout.SceneChildMeasurer;
import club.heiqi.uilib.ui.scene.layout.SceneGeometryView;
import club.heiqi.uilib.ui.scene.layout.Size;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.paint.PaintPlanBuilder;
import club.heiqi.uilib.ui.scene.runtime.BindingActivation;
import club.heiqi.uilib.ui.scene.semantics.SceneSemantics;
import club.heiqi.uilib.ui.scene.runtime.SceneRuntime;
import club.heiqi.uilib.ui.scene.text.SceneTextMeasurer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/** 行视图的拥有与呈现协调；纯度量留在索引，实际节点始终走同一runtime。 */
final class VirtualCollectionController<T, K> implements SceneControl {
    private enum DataChange { NONE, CONTENT, ORDER }

    private static final class Row<T, K> {
        final K key;
        final Signal<T> value;
        final SceneNode node;
        Row(K key, Signal<T> value, SceneNode node) { this.key = key; this.value = value; this.node = node; }
    }

    private final ScenePageContext page;
    private final SceneRuntime runtime;
    private final ReadableSignal<List<T>> source;
    private final Function<T, K> key;
    private final Function<ReadableSignal<T>, SceneNode> declaration;
    private final ReadableSignal<SceneVirtualList.Options> options;
    private final ReadableSignal<?> measurementCondition;
    private final ReadableSignal<SceneControlMetrics> controlMetrics;
    private Object measuredCondition;
    private final VirtualHeightIndex<K> heights = new VirtualHeightIndex<>();
    private Map<K, T> values = Collections.emptyMap();
    private final Map<K, Row<T, K>> rows = new LinkedHashMap<>();
    private final Set<K> reflow = new LinkedHashSet<>();
    private final Signal<Long> viewRevision, logicalRevision;
    private long logicalClock;
    private SceneSemantics.Role semanticRole = SceneSemantics.Role.LIST, itemSemanticRole = SceneSemantics.Role.LIST_ITEM;
    private final Map<SceneNode, Integer> measured = new HashMap<>();
    private List<K> order = Collections.emptyList();
    @Override public int inspectionLogicalItemCount(SceneNode node) { return order.size(); }
    @Override public int inspectionInstantiatedItemCount(SceneNode node) { return rows.size(); }
    private SceneNode root;
    private int width, height, offset, estimate, gap;
    private int columns = 1, columnGap;
    private boolean grid;
    private long metrics = Long.MIN_VALUE, revision;
    private Set<K> navigationRows = Collections.emptySet();
    private VirtualCollectionPosition<K> positioning;
    private boolean dataChanged;
    private List<T> published;
    private int measuredWidth = -1;
    private SceneGeometryView stableGeometry;
    private boolean active;

    VirtualCollectionController(ScenePageContext page, ReadableSignal<List<T>> source, Function<T, K> key,
            Function<ReadableSignal<T>, SceneNode> declaration, ReadableSignal<SceneVirtualList.Options> options,
            ReadableSignal<?> measurementCondition, ReadableSignal<SceneControlMetrics> controlMetrics) {
        this.page = page; runtime = page.runtime(); this.source = source; this.key = key;
        this.declaration = declaration; this.options = options; this.measurementCondition = measurementCondition;
        this.controlMetrics = Objects.requireNonNull(controlMetrics, "集合角色度量");
        viewRevision = page.domain().signal(0L); logicalRevision = page.domain().signal(0L);
    }

    /** 复合控件按真实行声明所属语义角色。 */
    void semanticRoles(SceneSemantics.Role collection, SceneSemantics.Role item) { semanticRole = collection; itemSemanticRole = item; }
    int logicalPosition(K identity) { logicalRevision.get(); return heights.position(identity) + 1; }
    int logicalCount() { logicalRevision.get(); return order.size(); }
    @Override public SceneSemantics semantics(SceneNode node) {
        logicalRevision.get();
        if (semanticRole == null) return null;
        SceneSemantics.Builder result = SceneSemantics.builder(semanticRole).count(order.size());
        if (grid) result.tableSize(heights.rowCount(), Math.min(columns, order.size()));
        return result.build();
    }
    private SceneSemantics itemSemantics(K identity, SceneNode node) {
        int position = logicalPosition(identity);
        if (itemSemanticRole == null || position <= 0) return null;
        // 集合只补普通内容的条目角色；正式控件的角色、状态和动作仍由其真实描述决定。
        SceneSemantics content = node.control() == null ? null : node.control().semantics(node);
        SceneSemantics.Role role = content == null ? null : content.values.role;
        SceneSemantics.Builder result = SceneSemantics.builder(
                role == null || role == SceneSemantics.Role.LABEL ? itemSemanticRole : null);
        if (grid) {
            result.cell((position - 1) / columns + 1, (position - 1) % columns + 1,
                    heights.rowCount(), Math.min(columns, order.size()));
        }
        return result.position(position, order.size()).build();
    }

    void attach(SceneNode node) {
        root = node;
        positioning = new VirtualCollectionPosition<>(runtime, root, heights);
        node.own(this::dispose);
        node.bind((ownerRuntime, self, owner) -> {
            active = true;
            published = null; metrics = Long.MIN_VALUE;
            // 导航、滚动与焦点只改变准备范围，不应令派生数据源重新枚举所有业务键。
            ReadableSignal<List<T>> data = page.domain().computed(owner, source::get);
            Observation observation = page.domain().observe(owner, () -> settle(data.get()),
                    () -> runtime.invalidateBinding(root));
            owner.own(runtime.observeGeometry(root, this::geometry));
            return new BindingActivation() {
                public void refresh() { observation.refresh(); }
                public void close() {
                    active = false;
                    navigationRows = Collections.emptySet();
                    positioning.reset();
                    observation.close();
                    reflow.clear();
                    width = height = offset = 0; measured.clear(); measuredWidth = -1; stableGeometry = null;
                }
            };
        });
    }

    private void settle(List<T> current) {
        viewRevision.get();
        SceneVirtualList.Options policy = Objects.requireNonNull(options.get(), "集合选项");
        DataChange change = publish(Objects.requireNonNull(current, "集合数据"));
        updateMetrics(policy, change);
        positioning.validate();
        Set<K> retained = retainedRows();
        boolean hasRetainedRows = !retained.isEmpty();
        // 普通滚动已按索引去重、排序，只有视口外还有保留项时才需合并键集。
        Collection<K> needed = hasRetainedRows ? retained : new ArrayList<>(rows.size());
        includeViewport(needed, policy);
        if (change != DataChange.ORDER && sameRows(needed, hasRetainedRows)) {
            if (change == DataChange.CONTENT) {
                for (Row<T, K> row : rows.values()) row.value.set(values.get(row.key));
            }
            return;
        }
        reconcileRows(needed, hasRetainedRows, change);
    }

    private DataChange publish(List<T> current) {
        if (current == published) return DataChange.NONE;
        List<K> next = new ArrayList<>(current.size());
        Map<K, T> nextValues = new HashMap<>();
        boolean contentChanged = false;
        for (T value : current) {
            K identity = Objects.requireNonNull(key.apply(value), "集合键");
            if (nextValues.containsKey(identity)) {
                throw new IllegalArgumentException("集合业务键重复: " + root.id() + " / " + identity);
            }
            nextValues.put(identity, value);
            next.add(identity);
            if (!Objects.equals(values.get(identity), value)) {
                heights.stale(identity);
                contentChanged = true;
            }
        }
        boolean orderChanged = !order.equals(next);
        values = nextValues;
        order = next;
        published = current;
        if (orderChanged) {
            dataChanged = true;
            positioning.dataReordered();
            return DataChange.ORDER;
        }
        if (!contentChanged) return DataChange.NONE;
        if (!dataChanged) positioning.beginAnchor(offset);
        return DataChange.CONTENT;
    }

    private void updateMetrics(SceneVirtualList.Options policy, DataChange change) {
        SceneControlMetrics currentMetrics = controlMetrics.get();
        int nextEstimate = policy.estimate > 0 ? policy.estimate : currentMetrics.rowHeightEstimate;
        long nextMetrics = runtime.metricsRevision().get();
        // 高度条件包含当前角色度量，密度变化后沿原锚点重新准备实际行高。
        Object nextCondition = Arrays.asList(measurementCondition.get(), currentMetrics.layoutKey());
        boolean conditionChanged = !Objects.equals(measuredCondition, nextCondition);
        SceneGrid.Policy layout = policy.grid;
        int nextColumns = layout == null ? 1 : layout.capacity(width);
        int nextColumnGap = layout == null ? 0 : layout.columnGap;
        int nextGap = layout == null ? root.gap() : layout.rowGap;
        boolean structureChanged = nextColumns != columns || grid != (layout != null);
        boolean reset = nextMetrics != metrics || estimate != nextEstimate || measuredWidth != width || conditionChanged
                || structureChanged || nextColumnGap != columnGap;
        boolean spacingChanged = gap != nextGap;
        boolean orderChanged = change == DataChange.ORDER;
        // 同键值更新只结束受影响高度的精确资格；前缀索引仅随结构或全局度量条件重建。
        if (orderChanged || reset || spacingChanged) {
            if ((grid || layout != null) && reflow.isEmpty() && height > 0) {
                // 估算校正不能先销毁仍在屏内的卡片。仅保留换代前的一个可见窗口，不累加预取范围。
                int limit = rowLimit((long) offset + height);
                for (int i = heights.at(offset); i < limit; i = heights.nextVisible(i)) {
                    K identity = heights.key(i);
                    if (rows.containsKey(identity)) reflow.add(identity);
                }
            }
            if (!dataChanged && (reset || spacingChanged)) positioning.beginAnchor(offset);
            heights.reconcile(order, nextEstimate, nextGap, reset, nextColumns);
            metrics = nextMetrics;
            estimate = nextEstimate;
            grid = layout != null;
            columns = nextColumns;
            columnGap = nextColumnGap;
            gap = nextGap;
            measuredWidth = width;
            measuredCondition = nextCondition;
        }
        // 内部高度资格变化也须通过正式排列取得本批度量，不能只依赖单元格恰好改了节点属性。
        if (change != DataChange.NONE || reset || spacingChanged) viewRevision.set(++revision);
        if (orderChanged || structureChanged) logicalRevision.set(++logicalClock);
    }

    private Set<K> retainedRows() {
        List<SceneNode> retainedFocus = runtime.focusRouter().retainedFocus().get();
        SceneNode pressed = runtime.pointerRouter().pressedTarget().get();
        Set<K> needed = new LinkedHashSet<>();
        reflow.retainAll(values.keySet());
        needed.addAll(reflow);
        // 度量换代后保留原视口锚点，待取得新行高再完成锚定。
        positioning.retain(needed);
        for (K identity : navigationRows) if (values.containsKey(identity)) needed.add(identity);
        retainInput(needed, pressed);
        for (SceneNode focused : retainedFocus) retainInput(needed, focused);
        // 额外保留项也要连同本行兄弟一起度量。换列时不卸载持有焦点或手势的卡片。
        if (columns > 1 && !needed.isEmpty()) {
            Set<Integer> starts = new LinkedHashSet<>();
            for (K identity : needed) starts.add(heights.first(heights.position(identity)));
            for (int start : starts) {
                int end = heights.after(start);
                for (int i = start; i < end; i++) needed.add(heights.key(i));
            }
        }
        return needed;
    }

    private void retainInput(Set<K> needed, SceneNode target) {
        K identity = keyContaining(target);
        if (identity != null && values.containsKey(identity)) needed.add(identity);
    }

    /** 视口末端为开区间，定位最后一个像素所在整行即可，无须逐项查前缀高度。 */
    private int rowLimit(long end) {
        if (end <= 0) return 0;
        int last = heights.at(end - 1);
        return last == heights.size() ? last : heights.after(last);
    }

    private void includeViewport(Collection<K> needed, SceneVirtualList.Options policy) {
        int prefetch = policy.overscan >= 0 ? policy.overscan : height;
        int from = heights.at(Math.max(0L, (long) offset - prefetch));
        int limit = grid && height == 0 ? 0 : rowLimit((long) offset + height + prefetch);
        for (int i = from; i < limit; i = heights.nextVisible(i)) {
            needed.add(heights.key(i));
        }
    }

    /** 焦点、按压或像素滚动可落在同一窗口。仅在原声明仍按序拥有这些挂载时复用。 */
    private boolean sameRows(Collection<K> needed, boolean hasRetainedRows) {
        List<SceneNode> children = root.children();
        if (needed.size() != rows.size() || children.size() != rows.size()) return false;
        if (hasRetainedRows && !needed.containsAll(rows.keySet())) return false;
        Collection<K> ordered = hasRetainedRows ? rows.keySet() : needed;
        int index = 0;
        for (K identity : ordered) {
            SceneNode node = children.get(index++);
            if (node != rowNode(identity) || node.destroyed()
                    || node.runtime() != runtime || node.parent() != root || node.logicalOwner() != this) {
                return false;
            }
        }
        return true;
    }

    private void reconcileRows(Collection<K> needed, boolean hasRetainedRows, DataChange change) {
        List<Row<T, K>> nextRows = new ArrayList<>(needed.size());
        List<SceneNode> acquired = new ArrayList<>();
        try {
            for (K identity : needed) {
                Row<T, K> row = rows.get(identity);
                if (row == null || row.node.destroyed()) {
                    Signal<T> value = page.domain().signal(values.get(identity));
                    SceneNode child = Objects.requireNonNull(declaration.apply(value), "集合行声明");
                    if (child.destroyed() || child.runtime() != null || child.parent() != null)
                        throw new IllegalArgumentException("集合行不能重复拥有: " + identity);
                    acquired.add(child);
                    // 只为当前真实行注册低优先默认；调用方的局部角色/名称覆盖保持原顺序。
                    child.bind((ownerRuntime, self, owner) -> ownerRuntime.bindDefaultSemantics(self, () -> itemSemantics(identity, self)));
                    row = new Row<>(identity, value, child);
                } else if (change != DataChange.NONE) {
                    row.value.set(values.get(identity));
                }
                nextRows.add(row);
            }
            // 视口按逻辑顺序加入，只有额外保留行可能打乱几何与 Tab 共用的顺序。
            if (hasRetainedRows) {
                nextRows.sort((left, right) -> Integer.compare(heights.position(left.key), heights.position(right.key)));
            }
            List<SceneNode> nextNodes = new ArrayList<>(nextRows.size());
            for (Row<T, K> row : nextRows) nextNodes.add(row.node);
            runtime.reconcile(root, nextNodes, this, true);
            rows.clear();
            for (Row<T, K> row : nextRows) rows.put(row.key, row);
        } catch (RuntimeException | Error failure) {
            // 尚未交给正式树的声明同样已取得资源，失败时结束它们，保留原构造错误。
            for (SceneNode child : acquired) if (child.runtime() == null && child.parent() == null) {
                try { child.destroy(); }
                catch (RuntimeException | Error cleanup) { if (cleanup != failure) failure.addSuppressed(cleanup); }
            }
            throw failure;
        }
    }

    @Override public List<ReadableSignal<?>> arrangementDependencies(SceneNode node) {
        return Arrays.asList(viewRevision, runtime.metricsRevision());
    }

    @Override public MeasuredSize measure(SceneNode node, Constraints body, SceneTextMeasurer text) {
        return new MeasuredSize(0, 0);
    }

    @Override public ChildPlacements arrange(SceneNode node, LayoutBox allocated, SceneChildMeasurer children) {
        int padding = node.padding();
        int available = Math.max(0, allocated.width - padding * 2);
        measured.clear();
        List<ChildPlacements.Entry> result = new ArrayList<>();
        Set<SceneNode> flow = new java.util.HashSet<>(children.flowChildren());
        if (grid) {
            arrangeGrid(children, flow, result, padding, available);
        } else {
            for (Row<T, K> row : rows.values()) {
                int position = heights.position(row.key);
                if (position < 0) continue;
                if (!flow.contains(row.node)) { measured.put(row.node, -1); continue; }
                MeasuredSize actual = children.measureChild(row.node, new Constraints(available, Integer.MAX_VALUE));
                int rowWidth = row.node.width().mode == Size.Mode.FILL ? row.node.width().constrain(available) : actual.width;
                measured.put(row.node, actual.height);
                long y = (long) padding + heights.start(position);
                if (y > Integer.MAX_VALUE) throw new IllegalArgumentException("集合行位置超出scene范围: " + row.key);
                result.add(new ChildPlacements.Entry(row.node, new LayoutBox(padding, (int)y, rowWidth, actual.height)));
            }
        }
        // 首次取得正文宽度前，单列估算不是网格的真实总范围。
        long extent = grid && width == 0 && height == 0 ? 0L : (long) heights.extent() + padding * 2L;
        if (extent > Integer.MAX_VALUE) throw new IllegalArgumentException("集合内容高度超出scene范围");
        return new ChildPlacements(result, new MeasuredSize(allocated.width, (int)extent));
    }

    private void arrangeGrid(SceneChildMeasurer children, Set<SceneNode> flow, List<ChildPlacements.Entry> result,
            int padding, int available) {
        // 收窄窗口的首批可能仍有上一批的列数；本次几何发布后按新宽度重新准备。
        SceneGrid.Tracks tracks = new SceneGrid.Tracks(Math.max(available, (columns - 1) * columnGap), columns, columnGap);
        List<SceneNode> line = new ArrayList<>();
        for (Row<T, K> item : rows.values()) {
            int position = heights.position(item.key);
            line.add(flow.contains(item.node) ? item.node : null);
            if (position + 1 != heights.after(position)) continue;
            long y = (long) padding + heights.start(position);
            if (y > Integer.MAX_VALUE) throw new IllegalArgumentException("集合行位置超出scene范围: " + item.key);
            int actual = tracks.layoutRow(line, 0, line.size(), children, result, padding, (int) y);
            int first = heights.first(position);
            for (int i = 0; i < line.size(); i++) {
                SceneNode node = rowNode(heights.key(first + i));
                measured.put(node, line.get(i) == null ? -1 : actual);
            }
            line.clear();
        }
    }

    private boolean commitHeights() {
        int height = -1;
        boolean corrected = false;
        for (Row<T, K> item : rows.values()) {
            Integer actual = measured.get(item.node);
            if (actual == null) continue;
            height = Math.max(height, actual);
            if (columns > 1) {
                int position = heights.position(item.key);
                if (position + 1 != heights.after(position)) continue;
            }
            corrected |= height < 0 ? heights.omit(item.key) : heights.measure(item.key, height);
            height = -1;
        }
        return corrected;
    }

    private void geometry(SceneGeometryView worldGeometry) {
        SceneGeometryView geometry = worldGeometry == null ? null : worldGeometry.asControl(root);
        if (!active || root.runtime() != runtime) return;
        SceneGeometryView.Entry view = geometry == null ? null : geometry.get(root);
        if (view == null) {
            stableGeometry = null;
            positioning.unavailable();
            return;
        }
        positioning.validate();
        int nextWidth = Math.max(0, view.box.width - root.padding() * 2);
        int nextHeight = Math.max(0, view.box.height - root.padding() * 2);
        int nextOffset = view.scrollOffset;
        long intent = runtime.scrollIntentRevision(root);
        positioning.observeIntent(intent);
        if (nextWidth != width && !dataChanged) positioning.beginAnchor(offset);
        boolean changed = nextWidth != width || nextHeight != height || nextOffset != offset || !grid && gap != root.gap();
        boolean corrected = commitHeights();
        if (corrected && !dataChanged && intent == positioning.observedIntent()) positioning.beginAnchor(offset);
        width = nextWidth; height = nextHeight; offset = nextOffset;
        if (positioning.endPending()) {
            // 先校正同一ScrollPosition，再判断该窗口及末行是否已取得同批真实事实。
            positioning.correctEnd(view);
            offset = runtime.scrollOffset(root);
            SceneNode last = rowNode(positioning.endKey());
            changed |= positioning.finishEnd(geometry, last, Integer.valueOf(-1).equals(measured.get(last)),
                    !corrected && rangePrepared(), offset);
        } else if (positioning.revealPending()) {
            SceneNode row = rowNode(positioning.revealKey());
            changed |= positioning.advanceReveal(geometry, row, Integer.valueOf(-1).equals(measured.get(row)),
                    !corrected && rangePrepared());
        } else {
            positioning.correctAnchor();
            offset = runtime.scrollOffset(root);
        }
        positioning.remember(offset);
        dataChanged = false;
        stableGeometry = corrected ? null : geometry;
        if (!reflow.isEmpty() && !changed && !corrected && rangePrepared()) {
            reflow.clear();
            changed = true;
        }
        if (changed || corrected) viewRevision.set(++revision);
    }

    private SceneNode rowNode(K key) {
        Row<T, K> row = rows.get(key);
        return row == null ? null : row.node;
    }

    private boolean rangePrepared() {
        int limit = rowLimit((long) offset + height);
        for (int i = heights.at(offset); i < limit; i = heights.nextVisible(i))
            if (!rows.containsKey(heights.key(i)) || !heights.known(heights.key(i))) return false;
        return true;
    }

    private SceneNode firstFocusable(SceneNode node) {
        if (!runtime.interactive(node)) return null;
        if (node.focusable()) return node;
        for (SceneNode child : node.children()) { SceneNode found = firstFocusable(child); if (found != null) return found; }
        return null;
    }

    @Override public SceneFocusTraversal focusTraversal(SceneNode node) {
        return new SceneFocusTraversal() {
            public Cursor begin(SceneNode from, boolean backward) {
                return new LogicalNavigation(from, backward, keyContaining(from));
            }
            public DirectionalCursor beginDirection(SceneNode from, SceneNavigationEvent direction, LayoutBox origin) {
                return new DirectionalNavigation(from, direction, origin);
            }
        };
    }

    private K keyContaining(SceneNode target) {
        // 每个输入联系只沿父链找一次直属行，避免对全部驻留行逐一回溯焦点祖先。
        while (target != null && target.parent() != root) target = target.parent();
        if (target == null) return null;
        for (Row<T, K> row : rows.values()) if (row.node == target) return row.key;
        return null;
    }

    SceneFocusTraversal.Cursor beginAt(K key, boolean backward) { return beginAt(key, backward, true); }

    SceneFocusTraversal.Cursor beginAt(K key, boolean backward, boolean reveal) {
        SceneFocusTraversal.Cursor delegate = new LogicalNavigation(null, backward, Objects.requireNonNull(key, "起点键"));
        return new SceneFocusTraversal.Cursor() {
            public SceneFocusTraversal.Result prepare() {
                SceneFocusTraversal.Result result = delegate.prepare();
                if (reveal && result.status == SceneFocusTraversal.Result.Status.READY) runtime.requestInputReveal(result.target);
                return result;
            }
            public void close() { delegate.close(); }
        };
    }

    private K keyAt(int index) {
        return index >= 0 && index < heights.size() ? heights.key(index) : null;
    }

    /** 只跨批次保留业务键。等待期间删掉目标应取消意图，删掉前缀则按目标的新位置继续。 */
    private abstract class RowNavigation {
        K candidate;
        boolean closed;
        private Set<K> requested;

        final Result awaitRow() {
            return awaitRows(Collections.singleton(candidate));
        }

        final Result awaitRows(Set<K> keys) {
            if (requested != navigationRows || !keys.equals(requested)) {
                requested = keys;
                navigationRows = keys;
                viewRevision.set(++revision);
            }
            return Result.waiting();
        }

        abstract void closeChild();

        public final void close() {
            if (closed) return;
            closed = true;
            try {
                // 每次等待使用本游标的键集。子游标退出可同步发起新导航，先释放本次联系。
                if (navigationRows == requested) {
                    navigationRows = Collections.emptySet();
                    viewRevision.set(++revision);
                }
            } finally {
                closeChild();
            }
        }
    }

    private final class LogicalNavigation extends RowNavigation implements SceneFocusTraversal.Cursor {
        private final boolean backward;
        private SceneNode after;
        private SceneFocusTraversal.Cursor rowCursor;
        private boolean initialized;

        LogicalNavigation(SceneNode from, boolean backward, K fromKey) {
            this.backward = backward;
            after = from;
            candidate = fromKey;
        }

        @Override public Result prepare() {
            if (closed || !active) return Result.cancelled();
            if (published == null) return Result.waiting();
            if (!initialized) {
                initialized = true;
                if (candidate == null) candidate = keyAt(backward ? heights.size() - 1 : 0);
            }
            while (candidate != null) {
                int position = heights.position(candidate);
                if (position < 0) return Result.cancelled();
                SceneNode row = rowNode(candidate);
                if (row == null || row.runtime() != runtime) return awaitRow();
                if (rowCursor == null) {
                    SceneFocusTraversal.Cursor next = runtime.beginFocusTraversal(row, after, backward);
                    if (closed || !active) {
                        next.close();
                        return Result.cancelled();
                    }
                    rowCursor = next;
                }
                Result result = rowCursor.prepare();
                if (closed || !active) return Result.cancelled();
                if (result.status == Result.Status.WAITING) return awaitRow();
                if (result.status != Result.Status.END) return result;
                closeChild();
                if (closed || !active) return Result.cancelled();
                candidate = keyAt(position + (backward ? -1 : 1));
                after = null;
            }
            return Result.end();
        }

        @Override void closeChild() {
            SceneFocusTraversal.Cursor previous = rowCursor;
            rowCursor = null;
            if (previous != null) previous.close();
        }
    }

    private final class DirectionalNavigation extends RowNavigation implements SceneFocusTraversal.DirectionalCursor {
        private final SceneNode from;
        private final K fromKey;
        private final SceneNavigationEvent direction;
        private final LayoutBox origin;
        private final Set<K> visibleKeys = new LinkedHashSet<>();
        private boolean entering;
        private SceneFocusTraversal.DirectionalCursor search;

        DirectionalNavigation(SceneNode from, SceneNavigationEvent direction, LayoutBox origin) {
            this.from = from;
            this.direction = direction;
            this.origin = origin;
            fromKey = keyContaining(from);
            candidate = fromKey;
            entering = fromKey == null;
        }

        @Override public Result prepare(SceneGeometryView worldGeometry) {
            if (closed || !active || !runtime.interactive(root)) return Result.cancelled();
            if (fromKey != null && !values.containsKey(fromKey)) return Result.cancelled();
            SceneGeometryView geometry = worldGeometry.world();
            if (geometry.asControl(root) != stableGeometry) return Result.waiting();
            SceneTransform frame = geometry.get(root).transform;
            double projection = projection(frame);
            int step = projection < 0 ? -1 : 1;
            SceneGeometryView.Entry source = geometry.get(from);
            LayoutBox start = source == null ? origin : source.box;
            if (entering) {
                Result result = prepareEntry(geometry, start);
                if (result.status != Result.Status.END) return result;
                entering = false;
                long edge = step > 0 ? offset : (long) offset + height;
                candidate = keyAt(Math.min(heights.size() - 1, heights.at(edge)));
            }
            boolean vertical = frame.identity() ? direction == SceneNavigationEvent.UP || direction == SceneNavigationEvent.DOWN
                    : Math.abs(projection) > Math.ulp(frame.maximumScale()) * 4;
            while (candidate != null) {
                int position = heights.position(candidate);
                if (position < 0) return Result.cancelled();
                Result result = prepareLine(geometry, start, position);
                if (result.status != Result.Status.END) return result;
                if (fromKey != null && !vertical) return Result.end();
                candidate = keyAt(step > 0 ? heights.after(position) : heights.first(position) - 1);
            }
            return Result.end();
        }

        private double projection(SceneTransform frame) {
            if (direction == SceneNavigationEvent.UP) return -frame.d;
            if (direction == SceneNavigationEvent.DOWN) return frame.d;
            return direction == SceneNavigationEvent.LEFT ? -frame.c : frame.c;
        }

        private Result prepareEntry(SceneGeometryView geometry, LayoutBox start) {
            // 外部先从当前可见行进入，只有内层游标需等待时才保留这些根。
            if (search == null) {
                List<SceneNode> visible = new ArrayList<>();
                for (Row<T, K> row : rows.values()) {
                    if (geometry.get(row.node) != null && !geometry.visibleRegion(row.node).empty()) {
                        visible.add(row.node);
                        visibleKeys.add(row.key);
                    }
                }
                search = runtime.beginDirectionalTraversal(visible, from, direction, start);
            }
            return prepareSearch(geometry);
        }

        private Result prepareLine(SceneGeometryView geometry, LayoutBox start, int position) {
            if (search == null) {
                List<SceneNode> line = new ArrayList<>();
                int end = heights.after(position);
                for (int i = heights.first(position); i < end; i++) {
                    K key = heights.key(i);
                    if (visibleKeys.contains(key)) continue;
                    SceneNode row = rowNode(key);
                    if (row == null || row.runtime() != runtime || geometry.get(row) == null
                            && !Integer.valueOf(-1).equals(measured.get(row))) {
                        return awaitRow();
                    }
                    line.add(row);
                }
                if (line.isEmpty()) return Result.end();
                search = runtime.beginDirectionalTraversal(line, from, direction, start);
            }
            return prepareSearch(geometry);
        }

        private Result prepareSearch(SceneGeometryView geometry) {
            Result result = search.prepare(geometry);
            if (closed || !active) return Result.cancelled();
            if (result.status == Result.Status.WAITING) return entering ? awaitRows(visibleKeys) : awaitRow();
            if (result.status != Result.Status.END) return result;
            closeChild();
            return closed || !active ? Result.cancelled() : result;
        }

        @Override void closeChild() {
            SceneFocusTraversal.DirectionalCursor previous = search;
            search = null;
            if (previous != null) previous.close();
        }
    }

    @Override public void scrollPositionRequested(SceneNode node, SceneNode.Axis axis, int requested,
            SceneScrollViewport.Snapshot previous) {
        if (axis != SceneNode.Axis.COLUMN || !active) return;
        positioning.scrollRequested(requested, previous);
        if (positioning.endPending()) viewRevision.set(++revision);
    }

    boolean request(K identity, boolean focus) { return request(identity, focus, this::firstFocusable); }

    boolean request(K identity, boolean focus, Function<SceneNode, SceneNode> focusTarget) {
        return request(identity, focus, focusTarget, null);
    }

    boolean continueFocus(K identity, club.heiqi.uilib.ui.scene.runtime.SceneFocusRouter.IntentHandle intent) {
        return request(identity, true, this::firstFocusable, intent);
    }

    private boolean request(K identity, boolean focus, Function<SceneNode, SceneNode> focusTarget,
            club.heiqi.uilib.ui.scene.runtime.SceneFocusRouter.IntentHandle intent) {
        page.domain().checkWrite();
        Objects.requireNonNull(identity, "key");
        if (!active || !runtime.interactive(root) || !values.containsKey(identity)
                || intent != null && !intent.getAsBoolean()) return false;
        positioning.request(identity, focus, focusTarget, intent);
        viewRevision.set(++revision);
        return true;
    }

    @Override public void paint(SceneNode node, SceneGeometryView geometry, PaintPlanBuilder target) { }

    private void dispose() {
        reflow.clear();
        rows.clear();
        values = Collections.emptyMap();
        measured.clear();
        heights.clear();
        order = Collections.emptyList();
        published = null;
        navigationRows = Collections.emptySet();
        positioning.reset();
    }
}
