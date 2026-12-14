package club.heiqi.uilib.ui.scene.control;

import club.heiqi.uilib.ui.reactive.Observation;
import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.reactive.Signal;
import club.heiqi.uilib.ui.scene.host.ScenePageContext;
import club.heiqi.uilib.ui.scene.input.SceneFocusTraversal;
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
    private final Map<K, T> values = new HashMap<>();
    private final Map<K, Row<T, K>> rows = new LinkedHashMap<>();
    private final Signal<Long> viewRevision, logicalRevision;
    private long logicalClock;
    private SceneSemantics.Role semanticRole = SceneSemantics.Role.LIST, itemSemanticRole = SceneSemantics.Role.LIST_ITEM;
    private final Map<SceneNode, Integer> measured = new HashMap<>();
    private List<K> order = Collections.emptyList();
    @Override public int inspectionLogicalItemCount(SceneNode node) { return order.size(); }
    @Override public int inspectionInstantiatedItemCount(SceneNode node) { return rows.size(); }
    private SceneNode root;
    private int width, height, offset, estimate, gap;
    private long metrics = Long.MIN_VALUE, revision;
    private K navigationKey;
    private Set<K> directionalEntryKeys = Collections.emptySet();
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
        return semanticRole == null ? null : SceneSemantics.builder(semanticRole).count(order.size()).build();
    }
    private SceneSemantics itemSemantics(K identity, SceneNode node) {
        int position = logicalPosition(identity);
        if (itemSemanticRole == null || position <= 0) return null;
        // 集合只补普通内容的条目角色；正式控件的角色、状态和动作仍由其真实描述决定。
        SceneSemantics content = node.control() == null ? null : node.control().semantics(node);
        SceneSemantics.Role role = content == null ? null : content.values.role;
        return SceneSemantics.builder(role == null || role == SceneSemantics.Role.LABEL ? itemSemanticRole : null)
                .position(position, order.size()).build();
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
                    active = false; navigationKey = null; directionalEntryKeys = Collections.emptySet(); positioning.reset();
                    observation.close();
                    width = height = offset = 0; measured.clear(); measuredWidth = -1; stableGeometry = null;
                }
            };
        });
    }

    private void settle(List<T> current) {
        viewRevision.get();
        List<SceneNode> retainedFocus = runtime.focusRouter().retainedFocus().get();
        SceneNode pressed = runtime.pointerRouter().pressedTarget().get();
        SceneVirtualList.Options policy = Objects.requireNonNull(options.get(), "集合选项");
        SceneControlMetrics currentMetrics = controlMetrics.get();
        int nextEstimate = policy.estimate > 0 ? policy.estimate : currentMetrics.rowHeightEstimate;
        long nextMetrics = runtime.metricsRevision().get();
        Objects.requireNonNull(current, "集合数据");
        boolean changed = current != published;
        // 高度条件包含当前角色度量，密度变化后沿原锚点重新准备实际行高。
        Object nextCondition = Arrays.asList(measurementCondition.get(), currentMetrics.layoutKey());
        boolean conditionChanged = !Objects.equals(measuredCondition, nextCondition);
        boolean reset = nextMetrics != metrics || estimate != nextEstimate || measuredWidth != width || conditionChanged;
        boolean spacingChanged = gap != root.gap(), contentChanged = false, orderChanged = false;
        if (changed) {
            List<K> next = new ArrayList<>(current.size());
            Map<K, T> nextValues = new HashMap<>();
            for (T value : current) {
                K identity = Objects.requireNonNull(key.apply(value), "集合键");
                if (nextValues.containsKey(identity))
                    throw new IllegalArgumentException("集合业务键重复: " + root.id() + " / " + identity);
                nextValues.put(identity, value); next.add(identity);
                T before = values.get(identity);
                if (!Objects.equals(before, value)) { heights.stale(identity); contentChanged = true; }
            }
            orderChanged = !order.equals(next);
            dataChanged |= orderChanged;
            if (orderChanged) positioning.dataReordered();
            else if (contentChanged && !dataChanged) positioning.beginAnchor(offset);
            values.clear(); values.putAll(nextValues); order = next;
            published = current;
        }
        // 同键值更新只结束受影响高度的精确资格；前缀索引仅随结构或全局度量条件重建。
        if (orderChanged || reset || spacingChanged) {
            if (!dataChanged && (reset || spacingChanged)) positioning.beginAnchor(offset);
            heights.reconcile(order, nextEstimate, root.gap(), reset);
            metrics = nextMetrics; estimate = nextEstimate; gap = root.gap(); measuredWidth = width; measuredCondition = nextCondition;
        }
        // 内部高度资格变化也须通过正式排列取得本批度量，不能只依赖单元格恰好改了节点属性。
        if (contentChanged || orderChanged || reset || spacingChanged) viewRevision.set(++revision);
        if (orderChanged) logicalRevision.set(++logicalClock);
        positioning.validate();
        Set<K> needed = new LinkedHashSet<>();
        int prefetch = policy.overscan >= 0 ? policy.overscan : height;
        int from = heights.at(Math.max(0L, (long) offset - prefetch));
        long end = (long) offset + height + prefetch;
        for (int i = from; i < heights.size() && heights.start(i) < end; i++) needed.add(heights.key(i));
        // 度量换代后保留原视口锚点，待取得新行高再完成锚定。
        positioning.retain(needed);
        if (navigationKey != null && values.containsKey(navigationKey)) needed.add(navigationKey);
        for (K identity : directionalEntryKeys) if (values.containsKey(identity)) needed.add(identity);
        for (Row<T, K> row : rows.values()) {
            boolean retained = contains(row.node, pressed);
            for (SceneNode focused : retainedFocus) retained |= contains(row.node, focused);
            if (values.containsKey(row.key) && retained) needed.add(row.key);
        }
        List<SceneNode> nextNodes = new ArrayList<>();
        Map<K, Row<T, K>> nextRows = new LinkedHashMap<>();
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
                } else row.value.set(values.get(identity));
                nextRows.put(identity, row);
            }
            // 准备行与有限保留行统一按真实逻辑顺序发布，供几何与 Tab 共用。
            List<K> sorted = new ArrayList<>(nextRows.keySet());
            sorted.sort((left, right) -> Integer.compare(heights.position(left), heights.position(right)));
            for (K identity : sorted) nextNodes.add(nextRows.get(identity).node);
            runtime.reconcile(root, nextNodes, this, true);
            rows.clear(); for (K identity : sorted) rows.put(identity, nextRows.get(identity));
        } catch (RuntimeException | Error failure) {
            // 尚未交给正式树的声明同样已取得资源，失败时结束它们，保留原构造错误。
            for (SceneNode child : acquired) if (child.runtime() == null && child.parent() == null) {
                try { child.destroy(); }
                catch (RuntimeException | Error cleanup) { if (cleanup != failure) failure.addSuppressed(cleanup); }
            }
            throw failure;
        }
    }

    private static boolean contains(SceneNode row, SceneNode target) {
        for (SceneNode cursor = target; cursor != null; cursor = cursor.parent()) if (cursor == row) return true;
        return false;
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
        long extent = (long) heights.extent() + padding * 2L;
        if (extent > Integer.MAX_VALUE) throw new IllegalArgumentException("集合内容高度超出scene范围");
        return new ChildPlacements(result, new MeasuredSize(allocated.width, (int)extent));
    }

    private void geometry(SceneGeometryView worldGeometry) {
        SceneGeometryView geometry = worldGeometry == null ? null : worldGeometry.asControl(root);
        if (!active || root.runtime() != runtime) return;
        if (geometry == null) { stableGeometry = null; positioning.unavailable(); return; }
        SceneGeometryView.Entry view = geometry.get(root);
        if (view == null) { positioning.unavailable(); return; }
        positioning.validate();
        int nextWidth = Math.max(0, view.box.width - root.padding() * 2);
        int nextHeight = Math.max(0, view.box.height - root.padding() * 2);
        int nextOffset = view.scrollOffset;
        long intent = runtime.scrollIntentRevision(root);
        positioning.observeIntent(intent);
        if (nextWidth != width && !dataChanged) positioning.beginAnchor(offset);
        boolean changed = nextWidth != width || nextHeight != height || nextOffset != offset || gap != root.gap();
        boolean corrected = false;
        for (Row<T, K> row : rows.values()) {
            Integer actual = measured.get(row.node);
            if (actual != null) corrected |= actual < 0 ? heights.omit(row.key) : heights.measure(row.key, actual);
        }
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
        if (changed || corrected) viewRevision.set(++revision);
    }

    private SceneNode rowNode(K key) {
        Row<T, K> row = rows.get(key);
        return row == null ? null : row.node;
    }

    private boolean rangePrepared() {
        for (int i = heights.at(offset); i < heights.size() && heights.start(i) < (long)offset + height; i++)
            if (!rows.containsKey(heights.key(i)) || !heights.known(heights.key(i))) return false;
        return true;
    }

    private SceneNode firstFocusable(SceneNode node) {
        if (!runtime.interactive(node)) return null;
        if (node.focusable() && runtime.interactive(node)) return node;
        for (SceneNode child : node.children()) { SceneNode found = firstFocusable(child); if (found != null) return found; }
        return null;
    }

    @Override public SceneFocusTraversal focusTraversal(SceneNode node) {
        return new SceneFocusTraversal() {
            public Cursor begin(SceneNode from, boolean backward) { return beginTraversal(from, backward); }
            public DirectionalCursor beginDirection(SceneNode from, SceneNavigationEvent direction, LayoutBox origin) {
                return beginDirectional(from, direction, origin);
            }
        };
    }

    private SceneFocusTraversal.Cursor beginTraversal(SceneNode from, boolean backward) {
        K initialKey = null;
        for (Row<T, K> row : rows.values()) if (contains(row.node, from)) { initialKey = row.key; break; }
        return beginTraversal(from, backward, initialKey);
    }

    SceneFocusTraversal.Cursor beginAt(K key, boolean backward) { return beginAt(key, backward, true); }

    SceneFocusTraversal.Cursor beginAt(K key, boolean backward, boolean reveal) {
        SceneFocusTraversal.Cursor delegate = beginTraversal(null, backward, Objects.requireNonNull(key, "起点键"));
        return new SceneFocusTraversal.Cursor() {
            public SceneFocusTraversal.Result prepare() {
                SceneFocusTraversal.Result result = delegate.prepare();
                if (reveal && result.status == SceneFocusTraversal.Result.Status.READY) runtime.requestInputReveal(result.target);
                return result;
            }
            public void close() { delegate.close(); }
        };
    }

    private SceneFocusTraversal.Cursor beginTraversal(SceneNode from, boolean backward, K fromKey) {
        return new SceneFocusTraversal.Cursor() {
            int position;
            SceneNode after = from;
            K candidate;
            SceneFocusTraversal.Cursor rowCursor;
            boolean initialized, closed;
            public SceneFocusTraversal.Result prepare() {
                if (closed || !active) return SceneFocusTraversal.Result.end();
                if (published == null) return SceneFocusTraversal.Result.waiting();
                if (!initialized) {
                    initialized = true; position = fromKey == null ? (backward ? heights.size() - 1 : 0) : heights.position(fromKey);
                }
                while (position >= 0 && position < heights.size()) {
                    if (candidate == null) candidate = heights.key(position);
                    if (!values.containsKey(candidate))
                        return SceneFocusTraversal.Result.cancelled();
                    Row<T, K> row = rows.get(candidate);
                    if (row == null || row.node.runtime() != runtime) {
                        if (!Objects.equals(navigationKey, candidate)) {
                            navigationKey = candidate; viewRevision.set(++revision);
                        }
                        return SceneFocusTraversal.Result.waiting();
                    }
                    if (rowCursor == null) rowCursor = runtime.beginFocusTraversal(row.node, after, backward);
                    SceneFocusTraversal.Result result = rowCursor.prepare();
                    if (result.status != SceneFocusTraversal.Result.Status.END) return result;
                    rowCursor.close(); rowCursor = null;
                    position = heights.position(candidate) + (backward ? -1 : 1);
                    candidate = null; after = null;
                }
                return SceneFocusTraversal.Result.end();
            }
            public void close() {
                if (closed) return;
                closed = true;
                try { if (rowCursor != null) rowCursor.close(); }
                finally {
                    rowCursor = null;
                    if (navigationKey != null) { navigationKey = null; viewRevision.set(++revision); }
                }
            }
        };
    }

    private SceneFocusTraversal.DirectionalCursor beginDirectional(SceneNode from, SceneNavigationEvent direction, LayoutBox origin) {
        K initial = null;
        for (Row<T, K> row : rows.values()) if (contains(row.node, from)) { initial = row.key; break; }
        final K fromKey = initial;
        final boolean layoutVertical = direction == SceneNavigationEvent.UP || direction == SceneNavigationEvent.DOWN;
        return new SceneFocusTraversal.DirectionalCursor() {
            int position = fromKey == null ? Math.min(heights.size() - 1, heights.at(offset)) : heights.position(fromKey);
            K candidate;
            boolean first = true, closed;
            final Set<K> visibleKeys = new LinkedHashSet<>();
            SceneFocusTraversal.DirectionalCursor search;
            public SceneFocusTraversal.Result prepare(SceneGeometryView worldGeometry) {
                SceneGeometryView geometry = worldGeometry.world();
                if (closed || !active || !runtime.interactive(root)) return SceneFocusTraversal.Result.cancelled();
                if (fromKey != null && !values.containsKey(fromKey)) return SceneFocusTraversal.Result.cancelled();
                if (geometry.asControl(root) != stableGeometry) return SceneFocusTraversal.Result.waiting();
                club.heiqi.uilib.ui.scene.geometry.SceneTransform frame = geometry.get(root).transform;
                double projection = direction == SceneNavigationEvent.UP ? -frame.d : direction == SceneNavigationEvent.DOWN ? frame.d
                        : direction == SceneNavigationEvent.LEFT ? -frame.c : frame.c;
                boolean vertical = frame.identity() ? layoutVertical : Math.abs(projection) > Math.ulp(frame.maximumScale()) * 4;
                int step = projection < 0 ? -1 : 1;
                LayoutBox start = geometry.get(from) == null ? origin : geometry.get(from).box;
                if (first && fromKey == null) {
                    // 外部入口只提供当前可见行；实际所属边界与普通候选仍由共同内核准备。
                    if (search == null) {
                        List<SceneNode> visible = new ArrayList<>();
                        for (Row<T, K> row : rows.values()) {
                            SceneGeometryView.Entry entry = geometry.get(row.node);
                            if (entry != null && !geometry.visibleRegion(row.node).empty()) {
                                visible.add(row.node); visibleKeys.add(row.key);
                            }
                        }
                        // 共享游标等待内集合期间，本控件有限保留其稳定根集合。
                        directionalEntryKeys = visibleKeys;
                        if (!visibleKeys.isEmpty()) viewRevision.set(++revision);
                        search = runtime.beginDirectionalTraversal(visible, from, direction, start);
                    }
                    SceneFocusTraversal.Result result = search.prepare(geometry);
                    if (closed) return SceneFocusTraversal.Result.cancelled();
                    if (result.status != SceneFocusTraversal.Result.Status.END) return result;
                    search.close(); search = null;
                    directionalEntryKeys = Collections.emptySet();
                    if (!visibleKeys.isEmpty()) viewRevision.set(++revision);
                    if (step < 0) position = Math.min(heights.size() - 1, heights.at((long)offset + height));
                }
                first = false;
                while (position >= 0 && position < heights.size()) {
                    if (candidate == null) candidate = heights.key(position);
                    if (!values.containsKey(candidate)) return SceneFocusTraversal.Result.cancelled();
                    // 可见入口的END已搜索这些行，完整行序只推进尚未搜索的逻辑行。
                    if (visibleKeys.contains(candidate)) { position = heights.position(candidate) + step; candidate = null; continue; }
                    Row<T, K> row = rows.get(candidate);
                    if (!Objects.equals(navigationKey, candidate)) { navigationKey = candidate; viewRevision.set(++revision); }
                    if (row == null || row.node.runtime() != runtime) return SceneFocusTraversal.Result.waiting();
                    if (geometry.get(row.node) == null && !Integer.valueOf(-1).equals(measured.get(row.node)))
                        return SceneFocusTraversal.Result.waiting();
                    if (search == null) search = runtime.beginDirectionalTraversal(Collections.singletonList(row.node), from, direction, start);
                    SceneFocusTraversal.Result result = search.prepare(geometry);
                    if (closed) return SceneFocusTraversal.Result.cancelled();
                    if (result.status != SceneFocusTraversal.Result.Status.END) return result;
                    search.close(); search = null;
                    if (fromKey != null && !vertical) return SceneFocusTraversal.Result.end();
                    position = heights.position(candidate) + step; candidate = null;
                }
                return SceneFocusTraversal.Result.end();
            }
            public void close() {
                if (closed) return;
                closed = true;
                try { if (search != null) search.close(); }
                finally {
                    search = null;
                    if (!directionalEntryKeys.isEmpty()) { directionalEntryKeys = Collections.emptySet(); viewRevision.set(++revision); }
                    if (navigationKey != null) { navigationKey = null; viewRevision.set(++revision); }
                }
            }
        };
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
        rows.clear(); values.clear(); measured.clear(); heights.clear(); order = Collections.emptyList();
        published = null; directionalEntryKeys = Collections.emptySet(); positioning.reset();
    }
}
