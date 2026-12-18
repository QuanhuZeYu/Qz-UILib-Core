package club.heiqi.uilib.ui.scene.runtime;

import club.heiqi.uilib.ui.reactive.Observation;
import club.heiqi.uilib.ui.reactive.Owner;
import club.heiqi.uilib.ui.reactive.ReactiveDomain;
import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.reactive.Signal;
import club.heiqi.uilib.ui.scene.control.SceneLayer;
import club.heiqi.uilib.ui.scene.control.SceneScrollResult;
import club.heiqi.uilib.ui.scene.control.SceneScrollViewport;
import club.heiqi.uilib.ui.scene.control.SceneTheme;
import club.heiqi.uilib.ui.scene.control.ScrollConfiguration;
import club.heiqi.uilib.ui.scene.edit.SceneCompositionTarget;
import club.heiqi.uilib.ui.scene.geometry.SceneMesh;
import club.heiqi.uilib.ui.scene.geometry.SceneTransform;
import club.heiqi.uilib.ui.scene.input.SceneEditContinuation;
import club.heiqi.uilib.ui.scene.input.SceneEditEvent;
import club.heiqi.uilib.ui.scene.input.SceneFocusTraversal;
import club.heiqi.uilib.ui.scene.input.SceneKey;
import club.heiqi.uilib.ui.scene.input.SceneKeyEvent;
import club.heiqi.uilib.ui.scene.input.SceneKeyInterpreter;
import club.heiqi.uilib.ui.scene.input.SceneNavigationEvent;
import club.heiqi.uilib.ui.scene.input.ScenePointerEvent;
import club.heiqi.uilib.ui.scene.input.SceneShortcut;
import club.heiqi.uilib.ui.scene.inspection.SceneInspectionSnapshot;
import club.heiqi.uilib.ui.scene.layout.LayoutBox;
import club.heiqi.uilib.ui.scene.layout.SceneGeometry;
import club.heiqi.uilib.ui.scene.layout.SceneGeometryView;
import club.heiqi.uilib.ui.scene.layout.SceneLayoutPresentation;
import club.heiqi.uilib.ui.scene.motion.EntranceOptions;
import club.heiqi.uilib.ui.scene.motion.MotionPolicy;
import club.heiqi.uilib.ui.scene.motion.MotionSpec;
import club.heiqi.uilib.ui.scene.motion.PresenceOptions;
import club.heiqi.uilib.ui.scene.motion.ScrollMotionOptions;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.paint.PaintPlan;
import club.heiqi.uilib.ui.scene.paint.PaintPlanBuilder;
import club.heiqi.uilib.ui.scene.semantics.SceneSemanticId;
import club.heiqi.uilib.ui.scene.semantics.SceneSemanticRequest;
import club.heiqi.uilib.ui.scene.semantics.SceneSemanticSnapshot;
import club.heiqi.uilib.ui.scene.semantics.SceneSemantics;
import club.heiqi.uilib.ui.scene.text.SceneTextMeasurer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongPredicate;
import java.util.function.Supplier;

/** 协调呈现与挂载生命周期，独立业务状态由其持有者管理。 */
public final class SceneRuntime implements AutoCloseable {
    private final Map<SceneNode, ScrollPosition> scrolling = new IdentityHashMap<>();
    private final List<SceneKeyContinuation> keyContinuations = new ArrayList<>();
    private final SceneShortcuts shortcuts = new SceneShortcuts(this);
    private final SceneScrollObservers scrollObservers = new SceneScrollObservers();
    private final SceneScrollDecorations scrollDecorations;
    private final SceneTooltipCoordinator tooltips;
    private final ScenePointerRouter pointerRouter;
    private final SceneFocusRouter focusRouter;
    private final Signal<SceneNode> keyboardPressed;
    private final ReactiveDomain domain;

    private final SceneTransitions transitions = new SceneTransitions();
    private final SceneLayoutMotions layoutMotions = new SceneLayoutMotions(this);
    private final ScenePresence presence = new ScenePresence(this);
    private final SceneEntrances entrances = new SceneEntrances(this);

    private final SceneScrollMotions scrollMotions = new SceneScrollMotions(this);
    private final Signal<MotionPolicy> motionPolicy;
    private Observation motionPolicySource;
    private volatile int scrollStep = ScrollConfiguration.KEY.defaultValue();
    private Owner scrollStepBinding;

    private boolean motionPolicyDirty;
    private final Signal<Long> interactionRevision;
    private long interactionClock;
    private final Map<SceneNode, Map<Object, Object>> motionChannels = new IdentityHashMap<>();

    private final Signal<Integer> viewportWidth;
    private final Signal<Integer> viewportHeight;
    private final Signal<Long> metricsGeneration;
    private final Owner owner;

    private final Map<SceneNode, Mount> mounts = new IdentityHashMap<>();
    private final List<SceneNode> roots = new ArrayList<>();
    private final Set<SceneNode> dirtyBindings = new LinkedHashSet<>();
    private final Set<SceneNode> inputFrames = new LinkedHashSet<>();
    private final SceneNavigationReveal navigationReveal = new SceneNavigationReveal(this);

    private boolean inputSampled;
    private long inputNanos;
    private boolean mutation;
    private boolean refreshingBindings;
    private boolean routing;
    private boolean disposed;
    private long revision;
    private long geometryRevision;
    private long measureRevision;
    private long wholeMeasureRevision;
    private long nodeMeasureRevisionClock;

    // 只引用布局发布的唯一几何；声明结算与来源事实未齐时不推进范围转换。
    private SceneGeometryView inputGeometry;
    private boolean inputGeometryReady;
    private long inputGeometryRevision = -1;
    private long layerPresenceRevision = -1;
    private long layerValidationRevision = -1;
    private boolean layersDeclared;
    private SceneNode logicalModal;
    private boolean logicalModalKnown;

    private final SceneComposition composition = new SceneComposition(this);
    private final SceneSemanticCoordinator semantics = new SceneSemanticCoordinator(this);
    private final SceneInspection inspection = new SceneInspection(this);

    private static final class Mount {
        final Object token = new Object();
        final Owner owner;
        final List<BindingActivation> bindings = new ArrayList<>();
        final List<BindingActivation> transfers = new ArrayList<>();
        long measureRevision;

        Mount(Owner owner, long measureRevision) {
            this.owner = owner;
            this.measureRevision = measureRevision;
        }
    }

    /** 视图位置属于挂载激活；声明scrollOffset仅在其值改变时作为显式跳转目标。 */
    private static final class ScrollPosition {
        int declaration;
        int value;
        int maximum;
        long intentRevision;
    }

    /** 宿主批次持有有限参与记录，批次结束时一并释放。 */
    public static final class InputFrame {
        private final List<MountHandle> participants = new ArrayList<>();
        private boolean cancelled;
    }

    /** KEY首段只走既有编辑/ESC链；应用命令等待本事件Effect成功结算。 */
    public enum KeyResult {
        IGNORED,
        EDITED,
        RESERVED
    }

    // 运行时访问与挂载身份。

    public SceneRuntime(ReactiveDomain domain) {
        this.domain = domain;
        domain.checkAccess();
        interactionRevision = domain.signal(0L);
        keyboardPressed = domain.signal(null);
        motionPolicy = domain.signal(MotionPolicy.NORMAL);
        viewportWidth = domain.signal(0);
        viewportHeight = domain.signal(0);
        metricsGeneration = domain.signal(0L);
        owner = domain.owner();
        pointerRouter = new ScenePointerRouter(this);
        focusRouter = new SceneFocusRouter(this);
        scrollDecorations = new SceneScrollDecorations(this);
        tooltips = new SceneTooltipCoordinator(this);
    }

    public ReactiveDomain domain() {
        return domain;
    }

    /** 供迟到输入与宿主结果只读检查运行时生命周期。 */
    public boolean alive() {
        domain.checkAccess();
        return !disposed;
    }

    public List<SceneNode> roots() {
        domain.checkAccess();
        return Collections.unmodifiableList(roots);
    }

    /** 同一 runtime 的帧管线共用此指针路由器与手势 owner。 */
    public ScenePointerRouter pointerRouter() {
        domain.checkAccess();
        return pointerRouter;
    }

    /** 同runtime唯一焦点权威；宿主与业务只观察投影或发受控命令。 */
    public SceneFocusRouter focusRouter() {
        domain.checkAccess();
        return focusRouter;
    }

    /** 为输入所有权捕获当前挂载身份；同runtime移动保留，detach/remount更换token。 */
    public MountHandle captureMount(SceneNode node) {
        checkAlive();
        Mount mount = mounts.get(node);
        if (mount == null) {
            throw new IllegalArgumentException("节点未挂载");
        }
        return new MountHandle(this, node, mount.token);
    }

    boolean isCurrentMount(SceneNode node, Object token) {
        domain.checkAccess();
        Mount mount = mounts.get(node);
        return !disposed && mount != null && mount.token == token;
    }

    public long revision() {
        domain.checkAccess();
        return revision;
    }

    public long geometryRevision() {
        domain.checkAccess();
        return geometryRevision;
    }

    /** 供帧管线区分内容测量输入与纯视图位置；未知声明变化仍按测量失效。 */
    public long measureRevision() {
        domain.checkAccess();
        return measureRevision;
    }

    public long wholeMeasureRevision() {
        domain.checkAccess();
        return wholeMeasureRevision;
    }

    /** 文字请求归当前挂载代际，重挂时重新建立。 */
    public long nodeMeasureRevision(SceneNode node) {
        domain.checkAccess();
        Mount mount = mounts.get(node);
        if (mount == null) {
            throw new IllegalArgumentException("节点未挂载到此运行时");
        }
        return mount.measureRevision;
    }

    public ReadableSignal<Long> interactionRevision() {
        return interactionRevision;
    }

    public void checkMutation() {
        domain.checkWrite();
        checkAlive();
        if (routing || !mutation) {
            throw new IllegalStateException("挂载后声明仅由呈现运行时更新");
        }
    }

    private void checkAlive() {
        domain.checkAccess();
        if (disposed) {
            throw new IllegalStateException("场景运行时已释放");
        }
    }

    private void command() {
        domain.checkWrite();
        checkAlive();
        if (routing) {
            throw new IllegalStateException("输入操作仅发布状态或意图");
        }
    }

    // 宿主事实与声明失效。

    /** 发布宿主根可用空间，子节点最终分配盒由布局维护。 */
    public ReadableSignal<Integer> viewportWidth() {
        return viewportWidth;
    }

    public ReadableSignal<Integer> viewportHeight() {
        return viewportHeight;
    }

    /** 发布当前度量资源修订，供缓存与按需内容追踪失效。 */
    public ReadableSignal<Long> metricsRevision() {
        return metricsGeneration::get;
    }

    /** 宿主帧管线在声明结算前发布根可用空间。 */
    public void prepareViewport(int width, int height) {
        checkAlive();
        domain.checkWrite();
        if (width < 0 || height < 0) {
            throw new IllegalArgumentException("宿主尺寸不能为负");
        }
        if (viewportWidth.get() != width || viewportHeight.get() != height) {
            inspection.record(null, SceneInspectionSnapshot.Category.VIEWPORT);
        }
        viewportWidth.set(width);
        viewportHeight.set(height);
    }

    public void prepareMetricsRevision(long revision) {
        command();
        if (metricsGeneration.get() != revision) {
            inspection.record(null, SceneInspectionSnapshot.Category.RESOURCE);
            metricsGeneration.set(revision);
        }
    }

    /** 焦点资格变化沿交互修订立即释放失活焦点，几何单独维护。 */
    public void invalidateInteraction() {
        domain.checkAccess();
        interactionRevision.set(++interactionClock);
        revision++;
        pointerRouter.revalidate();
        focusRouter.revalidate();
    }

    /** 无来源通知保留整体测量语义，供不能报告来源的扩展使用。 */
    public void invalidate() {
        domain.checkAccess();
        inspection.record(null, SceneInspectionSnapshot.Category.MEASURE);
        wholeMeasureRevision++;
        measureRevision++;
        invalidateArrangement();
    }

    /** 局部内容变更影响来源及祖先；共同几何仍由下一批完整控件回调建立。 */
    public void invalidate(SceneNode origin) {
        invalidateMeasurement(origin, refreshingBindings);
    }

    private void invalidateMeasurement(SceneNode origin, boolean deferInput) {
        domain.checkAccess();
        inspection.record(origin, SceneInspectionSnapshot.Category.MEASURE);
        semantics.invalidate(origin);
        if (origin == null || !mounts.containsKey(origin)) {
            invalidate();
            return;
        }
        scrollDecorations.changed(origin);
        long next = ++nodeMeasureRevisionClock;
        for (SceneNode node = origin; node != null; node = node.parent()) {
            Mount mount = mounts.get(node);
            if (mount == null) {
                break;
            }
            mount.measureRevision = next;
        }
        measureRevision++;
        markArrangement(origin);
        if (!deferInput) revalidateInput();
    }

    public void invalidateGeometry() {
        invalidateGeometry(null);
    }

    public void invalidateGeometry(SceneNode origin) {
        invalidateArrangement(origin);
    }

    private void invalidateArrangement() {
        invalidateArrangement(null);
    }

    private void invalidateArrangement(SceneNode origin) {
        markArrangement(origin);
        revalidateInput();
    }

    private void markArrangement(SceneNode origin) {
        domain.checkAccess();
        inspection.record(origin, SceneInspectionSnapshot.Category.ARRANGE);
        clearLogicalModal();
        revision++;
        geometryRevision++;
        inputGeometryReady = false;
    }

    // 结构、显隐、启用和模态变更立即取消失活 owner，不等下一帧。
    private void revalidateInput() {
        pointerRouter.revalidate();
        focusRouter.revalidate();
    }

    /** 结构/显隐/启用/模态变化才重验范围；普通文案和布局不触发重新选择。 */
    public void invalidateRange() {
        domain.checkAccess();
        inspection.record(null, SceneInspectionSnapshot.Category.RANGE);
        interactionRevision.set(++interactionClock);
        focusRouter.rangeChanged();
        invalidate();
    }

    public void invalidateRange(SceneNode origin) {
        domain.checkAccess();
        inspection.record(origin, SceneInspectionSnapshot.Category.RANGE);
        semantics.invalidate(origin);
        interactionRevision.set(++interactionClock);
        focusRouter.rangeChanged();
        invalidateMeasurement(origin, false);
    }

    private void invalidateRemovedRange(SceneNode formerParent) {
        if (formerParent != null) {
            invalidateRange(formerParent);
        } else {
            // 移除根没有仍挂载的祖先；仍更新共同几何与输入范围，不能清理其他根的文字。
            interactionRevision.set(++interactionClock);
            focusRouter.rangeChanged();
            measureRevision++;
            invalidateArrangement();
        }
    }

    public void invalidatePaint() {
        invalidatePaint(null);
    }

    public void invalidatePaint(SceneNode origin) {
        domain.checkAccess();
        inspection.record(origin, SceneInspectionSnapshot.Category.PAINT);
        revision++;
    }

    public void invalidateBinding(SceneNode node) {
        domain.checkAccess();
        inspection.record(node, SceneInspectionSnapshot.Category.BINDING);
        dirtyBindings.add(node);
    }

    // 挂载、拥有与声明子序列。

    public MountHandle attach(SceneNode parent, SceneNode root) {
        return attach(parent, root, null);
    }

    /** 根的逻辑拥有者参与同一迁移合同，挂载 Owner 只管理接入资源。 */
    public MountHandle attachOwned(SceneNode root, Object logicalScope) {
        return attach(null, root, Objects.requireNonNull(logicalScope, "logicalScope"));
    }

    private MountHandle attach(SceneNode parent, SceneNode root, Object logicalScope) {
        command();
        Objects.requireNonNull(root, "root");
        if (parent != null && !mounts.containsKey(parent)) {
            throw new IllegalArgumentException("父节点未挂载");
        }
        if (root.parent() != null || root.runtime() != null || root.destroyed()) {
            throw new IllegalArgumentException("节点不可重复挂载");
        }
        validateSubtree(root);
        mutation = true;
        try {
            root.frameworkParent(this, parent);
            if (parent != null) {
                root.frameworkOwnership(this, parent);
            } else if (logicalScope != null) {
                root.frameworkOwnership(this, logicalScope);
            }
            if (parent == null) {
                roots.add(root);
            }
            mountSubtree(root, parent == null ? owner : mounts.get(parent).owner);
            invalidateRange(parent == null ? root : parent);
            return new MountHandle(this, root, mounts.get(root).token);
        } catch (RuntimeException | Error failure) {
            Mount partial = mounts.get(root);
            if (partial != null) {
                try {
                    partial.owner.dispose();
                } catch (RuntimeException | Error cleanup) {
                    if (cleanup != failure) {
                        failure.addSuppressed(cleanup);
                    }
                }
                releaseSubtree(root);
            }
            roots.remove(root);
            root.frameworkParent(this, null);
            // 声明激活可在失败前显露模态；卸载部分挂载后也要结束该范围，不能留下幽灵输入范围。
            try {
                invalidateRemovedRange(parent);
            } catch (RuntimeException | Error cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        } finally {
            mutation = false;
        }
    }

    private void validateSubtree(SceneNode node) {
        if (node.destroyed() || node.retired() || node.runtime() != null) {
            throw new IllegalArgumentException("子树已挂载或销毁");
        }
        for (SceneNode child : node.children()) {
            validateSubtree(child);
        }
    }

    private void mountSubtree(SceneNode node, Owner parentOwner) {
        Mount mount = new Mount(parentOwner.child(), ++nodeMeasureRevisionClock);
        mounts.put(node, mount);
        clearLogicalModal();
        node.frameworkRuntime(this, true);
        semantics.mount(node);
        activateNodeBindings(node, mount);
        if (node.control() != null) {
            observeControlDependencies(node, mount);
        }
        BindingActivation semanticObservation = semantics.observe(node, mount.owner);
        mount.bindings.add(semanticObservation);
        mount.owner.own(semanticObservation);
        dirtyBindings.add(node);
        scrollDecorations.changed(node);
        for (SceneNode child : node.children()) {
            mountSubtree(child, mount.owner);
        }
    }

    private void activateNodeBindings(SceneNode node, Mount mount) {
        for (NodeBinding binding : node.bindings()) {
            BindingActivation active = binding.activate(this, node, mount.owner);
            if (binding instanceof MoveBinding) {
                if (!mount.transfers.isEmpty()) {
                    throw new IllegalArgumentException("节点具有多个移动声明: " + node.id());
                }
                mount.transfers.add(active);
            } else {
                mount.bindings.add(active);
            }
            mount.owner.own(active);
        }
    }

    private void observeControlDependencies(SceneNode node, Mount mount) {
        observeControl(
                node,
                mount,
                () -> node.control().measureDependencies(node),
                () -> invalidate(node));
        observeControl(
                node,
                mount,
                () -> node.control().arrangementDependencies(node),
                () -> invalidateGeometry(node));
        observeControl(
                node,
                mount,
                () -> node.control().paintDependencies(node),
                () -> invalidatePaint(node));
        Observation input =
                domain.observe(
                        mount.owner,
                        () -> {
                            if (node.control().nextInputNanos(node) == Long.MAX_VALUE) {
                                inputFrames.remove(node);
                            } else {
                                inputFrames.add(node);
                            }
                        },
                        () -> invalidateBinding(node));
        mount.bindings.add(
                new BindingActivation() {
                    public void refresh() {
                        input.refresh();
                    }

                    public void close() {
                        inputFrames.remove(node);
                        input.close();
                    }
                });
    }

    private void observeControl(
            SceneNode node,
            Mount mount,
            Supplier<List<ReadableSignal<?>>> sources,
            Runnable changed) {
        Observation dependencies =
                domain.observe(
                        mount.owner,
                        () -> {
                            for (ReadableSignal<?> source : sources.get()) {
                                source.get();
                            }
                        },
                        () -> {
                            invalidateBinding(node);
                            changed.run();
                        });
        mount.bindings.add(
                new BindingActivation() {
                    public void refresh() {
                        dependencies.refresh();
                    }

                    public void close() {
                        dependencies.close();
                    }
                });
    }

    private Mount requireMount(SceneNode node, Object token) {
        command();
        Mount mount = mounts.get(node);
        if (mount == null || mount.token != token) {
            throw new IllegalStateException("挂载句柄已结束");
        }
        return mount;
    }

    void detach(SceneNode node, Object token) {
        Mount mount = requireMount(node, token);
        SceneNode formerParent = node.parent();
        mutation = true;
        try {
            try {
                mount.owner.dispose();
            } finally {
                releaseSubtree(node);
                roots.remove(node);
                node.frameworkParent(this, null);
                invalidateRemovedRange(formerParent);
            }
        } finally {
            mutation = false;
        }
    }

    private void releaseSubtree(SceneNode node) {
        for (SceneNode bar : scrollDecorations.remove(node)) {
            releaseScrollDecoration(bar);
        }
        for (SceneNode child : node.children()) {
            releaseSubtree(child);
        }
        scrollMotions.remove(node);
        presence.release(node);
        layoutMotions.release(node);
        semantics.unmount(node);
        mounts.remove(node);
        clearLogicalModal();
        scrolling.remove(node);
        inputFrames.remove(node);
        dirtyBindings.remove(node);
        node.frameworkRuntime(this, false);
    }

    void move(SceneNode node, Object token, SceneNode next) {
        Mount mount = requireMount(node, token);
        if (node.parent() == next) {
            return;
        }
        if (next != null && !mounts.containsKey(next)) {
            throw new IllegalArgumentException("目标父节点未挂载");
        }
        for (SceneNode cursor = next; cursor != null; cursor = cursor.parent()) {
            if (cursor == node) {
                throw new IllegalArgumentException("节点不能包含自身");
            }
        }
        mutation = true;
        try {
            transferMounted(node, mount, next);
        } finally {
            mutation = false;
        }
    }

    void destroy(SceneNode node, Object token) {
        // 核心规格第 5 节：有效的永久删除即使释放失败也必须终止子树。
        // 先核验原挂载句柄，再进入永久删除与清理边界。
        requireMount(node, token);
        Throwable failure = null;
        try {
            detach(node, token);
        } catch (RuntimeException | Error error) {
            failure = error;
        }
        mutation = true;
        try {
            destroySubtree(node);
        } catch (RuntimeException | Error error) {
            failure = collectFailure(failure, error);
        } finally {
            mutation = false;
        }
        throwFailure(failure);
    }

    private void destroySubtree(SceneNode node) {
        node.frameworkDestroy(this);
    }

    /** 状态驱动同页移动，延续原绑定与挂载身份。 */
    public void relocate(SceneNode node, SceneNode next) {
        checkMutation();
        Mount mount = mounts.get(node);
        if (mount == null || (next != null && !mounts.containsKey(next))) {
            throw new IllegalArgumentException("移动节点或目标父未挂载: " + node.id());
        }
        if (node.parent() == next) {
            return;
        }
        for (SceneNode cursor = next; cursor != null; cursor = cursor.parent()) {
            if (cursor == node) {
                throw new IllegalArgumentException("移动形成环: " + node.id());
            }
        }
        transferMounted(node, mount, next);
    }

    /** 两种授权入口共用迁移步骤；保留挂载token与绑定，逻辑拥有权另行交接。 */
    private void transferMounted(SceneNode node, Mount mount, SceneNode next) {
        SceneNode formerParent = node.parent();
        mount.owner.moveTo(next == null ? owner : mounts.get(next).owner);
        roots.remove(node);
        node.frameworkParent(this, next);
        node.frameworkTransfer(this, next);
        if (next == null) {
            roots.add(node);
        }
        // 移动保留子树挂载；新旧父链都重新建立内容度量，移动节点按实际新约束匹配文字。
        invalidateRange(formerParent == null ? next : formerParent);
        if (formerParent != null && next != null) {
            invalidate(next);
        }
    }

    /** 更新声明子序列：延续保留节点，结束移除节点挂载，激活新增节点的当前来源。 */
    public void reconcile(SceneNode parent, List<SceneNode> declared) {
        reconcile(parent, declared, null);
    }

    /** 非 null 的声明作用域拥有条目；null 明示调用方保留。 */
    public void reconcile(SceneNode parent, List<SceneNode> declared, Object scope) {
        reconcile(parent, declared, scope, scope != null);
    }

    public void reconcile(SceneNode parent, List<SceneNode> declared, Object scope, boolean owned) {
        reconcile(parent, declared, scope, owned, null, null);
    }

    void reconcile(
            SceneNode parent,
            List<SceneNode> declared,
            Object scope,
            boolean owned,
            PresenceOptions exits,
            Map<SceneNode, ?> keys) {
        checkMutation();
        if (!mounts.containsKey(parent)) {
            throw new IllegalArgumentException("父节点未挂载");
        }
        List<SceneNode> next = new ArrayList<>(declared);
        Set<SceneNode> members = validateDeclaredChildren(parent, next, scope);
        presence.configureSource(scope, exits);
        if (parent.children().equals(next)) {
            adoptDeclaredOwnership(next, scope, owned);
            return;
        }
        settleExitedChildren(parent, members, scope, owned, exits, keys);
        attachDeclaredChildren(parent, next, scope, owned);
        publishChildrenOrder(parent, next, members);
    }

    /** 先核验全部结构身份，再核验声明拥有权；校验不改变挂载与逻辑归属。 */
    private Set<SceneNode> validateDeclaredChildren(
            SceneNode parent, List<SceneNode> next, Object scope) {
        Set<SceneNode> members =
                Collections.newSetFromMap(new IdentityHashMap<SceneNode, Boolean>());
        for (SceneNode node : next) {
            if (!members.add(node)) {
                throw new IllegalArgumentException("声明子序列重复节点");
            }
            validateDeclaredPlacement(parent, node);
        }
        for (SceneNode node : next) {
            if (node.parent() == parent && !belongsToDeclaration(node, parent, scope)) {
                throw new IllegalArgumentException("声明拥有权冲突: " + parent.id() + " -> " + node.id());
            }
        }
        return members;
    }

    private void validateDeclaredPlacement(SceneNode parent, SceneNode node) {
        if (node.parent() == parent) {
            return;
        }
        if (node.parent() != null || node.runtime() != null) {
            throw new IllegalArgumentException("新增节点已有归属");
        }
        validateSubtree(node);
        if (node == parent) {
            throw new IllegalArgumentException("节点不能包含自身");
        }
    }

    /** 首次声明可接管静态孩子，明确迁移后的孩子只归新拥有者管理。 */
    private boolean belongsToDeclaration(SceneNode node, SceneNode parent, Object scope) {
        return node.logicalOwner() == scope
                || (node.logicalOwner() == parent && !node.transferred());
    }

    private void adoptDeclaredOwnership(List<SceneNode> next, Object scope, boolean owned) {
        for (SceneNode node : next) {
            node.frameworkOwnership(this, scope, owned);
        }
    }

    /** 全部所属退出都完成清理后再暴露聚合异常，不接入后续新节点。 */
    private void settleExitedChildren(
            SceneNode parent,
            Set<SceneNode> members,
            Object scope,
            boolean owned,
            PresenceOptions exits,
            Map<SceneNode, ?> keys) {
        Throwable failure = null;
        for (SceneNode child : new ArrayList<>(parent.children())) {
            if (members.contains(child) || !belongsToDeclaration(child, parent, scope)) {
                continue;
            }
            try {
                removeDeclared(child, owned, exits, scope, keys == null ? child : keys.get(child));
            } catch (RuntimeException | Error error) {
                failure = collectFailure(failure, error);
            }
        }
        throwFailure(failure);
    }

    /** 存续孩子只更新声明拥有；只有新增孩子建立父归属与挂载。 */
    private void attachDeclaredChildren(
            SceneNode parent, List<SceneNode> next, Object scope, boolean owned) {
        for (SceneNode node : next) {
            boolean fresh = node.runtime() == null;
            if (fresh) {
                node.frameworkParent(this, parent);
            }
            node.frameworkOwnership(this, scope, owned);
            if (fresh) {
                mountDeclaredChild(parent, node, owned);
            }
        }
    }

    private void mountDeclaredChild(SceneNode parent, SceneNode node, boolean owned) {
        try {
            mountSubtree(node, mounts.get(parent).owner);
        } catch (RuntimeException | Error error) {
            try {
                removeDeclared(node, owned);
            } catch (RuntimeException | Error cleanup) {
                if (cleanup != error) {
                    error.addSuppressed(cleanup);
                }
            }
            throw error;
        }
    }

    private void publishChildrenOrder(
            SceneNode parent, List<SceneNode> next, Set<SceneNode> members) {
        // 迁入但不归当前声明拥有的孩子继续存续，沿原相对顺序排在本声明序列之前。
        // 与逐项 remove/append 的结果一致；同父节点只在此一次确定顺序，不迁移挂载 Owner。
        List<SceneNode> ordered = new ArrayList<>();
        for (SceneNode child : parent.children()) {
            if (!members.contains(child)) {
                ordered.add(child);
            }
        }
        ordered.addAll(next);
        parent.frameworkChildrenOrder(this, ordered);
        invalidateRange(parent);
    }

    private void removeDeclared(SceneNode node, boolean owned) {
        removeDeclared(node, owned, null, null, null);
    }

    private void removeDeclared(
            SceneNode node, boolean owned, PresenceOptions exits, Object scope, Object key) {
        boolean retained = owned && presence.retain(node, scope, key, exits);
        SceneNode formerParent = node.parent();
        Throwable failure = null;
        Mount mount = mounts.get(node);
        try {
            if (mount != null) {
                mount.owner.dispose();
            }
        } catch (RuntimeException | Error error) {
            failure = error;
        }
        releaseSubtree(node);
        node.frameworkParent(this, null);
        if (retained) {
            node.frameworkRetire(this);
        } else if (owned) {
            try {
                destroySubtree(node);
            } catch (RuntimeException | Error error) {
                failure = collectFailure(failure, error);
            }
        } else {
            node.frameworkOwnership(this, null);
        }
        try {
            invalidateRemovedRange(formerParent);
        } catch (RuntimeException | Error error) {
            failure = collectFailure(failure, error);
        }
        throwFailure(failure);
    }

    @Override
    public void close() {
        domain.checkAccess();
        if (disposed) {
            return;
        }
        command();
        // 扩展失焦失败归关闭错误边界，其余挂载与 Owner 资源继续逐项释放。
        Throwable failure = null;
        tooltips.close();
        try {
            pointerRouter.close();
        } catch (RuntimeException | Error e) {
            failure = e;
        }
        try {
            focusRouter.close();
        } catch (RuntimeException | Error e) {
            if (failure == null) {
                failure = e;
            } else if (e != failure) {
                failure.addSuppressed(e);
            }
        }
        for (SceneNode root : new ArrayList<>(roots)) {
            try {
                detach(root, mounts.get(root).token);
            } catch (RuntimeException | Error e) {
                if (failure == null) {
                    failure = e;
                } else if (e != failure) {
                    failure.addSuppressed(e);
                }
            }
        }
        try {
            owner.dispose();
        } catch (RuntimeException | Error e) {
            if (failure == null) {
                failure = e;
            } else if (e != failure) {
                failure.addSuppressed(e);
            }
        } finally {
            clearLogicalModal();
            inputGeometry = null;
            inputGeometryReady = false;
            navigationReveal.clear();
            inputFrames.clear();
            transitions.clear();
            motionChannels.clear();
            semantics.clear();
            scrollObservers.clear();
            inspection.close();
            disposed = true;
        }
        if (failure instanceof Error) {
            throw (Error) failure;
        }
        if (failure instanceof RuntimeException) {
            throw (RuntimeException) failure;
        }
    }

    // 呈现结算与持续输入批次。

    public void preparePresentation() {
        preparePresentation(System.nanoTime());
    }

    /** 帧协调传入本批单调时刻，重复结算复用该时刻的有限呈现值。 */
    public void preparePresentation(long frameNanos) {
        command();
        mutation = true;
        try {
            if (motionPolicyDirty) {
                motionPolicyDirty = false;
                motionPolicySource.refresh();
            }
            transitions.advance(frameNanos);
            presence.syncPolicy();
            do {
                settleBindingDeclarations();
                validateCurrentLayerPolicies();
                // 选择依赖已结算声明；其响应投影再结算绑定，首次回放即可显示。
                if (scopeFactsReady()) {
                    focusRouter.prepareScopes();
                }
                transitions.settleVisibility(interactionRevision.get());
                entrances.settleVisibility();
            } while (!dirtyBindings.isEmpty());
        } finally {
            mutation = false;
        }
    }

    /** 同批先完成转移，再结算原声明退出，条目生命周期按最终归属处理。 */
    private void settleBindingDeclarations() {
        while (!dirtyBindings.isEmpty() || scrollDecorations.pending()) {
            List<SceneNode> batch = new ArrayList<>(dirtyBindings);
            dirtyBindings.clear();
            refreshTransferDeclarations(batch);
            refreshNodeDeclarations(batch);
            scrollDecorations.settle();
        }
    }

    private void refreshTransferDeclarations(List<SceneNode> batch) {
        for (SceneNode node : batch) {
            Mount mount = mounts.get(node);
            if (mount != null) {
                for (BindingActivation active : mount.transfers) {
                    active.refresh();
                }
            }
        }
    }

    private void refreshNodeDeclarations(List<SceneNode> batch) {
        // 单批文案/尺寸投影可能涉及整篇文档。每项仍标记各自测量链，
        // 但只在批末重验一次输入范围；显式范围与交互变更仍同步生效。
        long before = geometryRevision;
        refreshingBindings = true;
        try {
            for (SceneNode node : batch) {
                Mount mount = mounts.get(node);
                if (mount != null) {
                    for (BindingActivation active : mount.bindings) {
                        active.refresh();
                    }
                }
            }
        } finally {
            refreshingBindings = false;
        }
        if (before != geometryRevision) revalidateInput();
    }

    /** 与过渡和物理输入共享的帧采样时刻。 */
    public long inputNanos() {
        domain.checkAccess();
        return transitions.now();
    }

    /** 宿主批次统一推进活动输入，current/prepare 复用该批时间与滚动结果。 */
    public void advanceInputFrame(SceneGeometryView geometry, long now, InputFrame frame) {
        command();
        if (inputSampled && now - inputNanos <= 0) {
            return;
        }
        inputSampled = true;
        inputNanos = now;
        if (inputFrames.isEmpty()) {
            return;
        }
        for (SceneNode node : new ArrayList<>(inputFrames)) {
            if (!inputFrames.contains(node)
                    || !mounts.containsKey(node)
                    || node.control() == null) {
                continue;
            }
            long next = domain.readOnly(() -> node.control().nextInputNanos(node));
            if (next == Long.MAX_VALUE || next - now > 0) {
                continue;
            }
            // 先登记再调用，handler 自身和域结算 Effect 失败都能清理无 pointer owner 的键盘手势。
            frame.participants.add(captureMount(node));
            boolean previous = routing;
            routing = true;
            try {
                node.control().inputFrame(node, geometry.asControl(node), now);
            } finally {
                routing = previous;
            }
        }
    }

    /** 重排后只同步本批实际推进且仍同挂载的控件，不重新扫描输入集合或推进时间。 复用原参与记录；同步失败仍由原批次 cancelInputFrame 清理并保留异常。 */
    public void refreshInputFrameGeometry(SceneGeometryView geometry, InputFrame frame) {
        command();
        if (frame.cancelled) {
            return;
        }
        for (MountHandle target : frame.participants) {
            if (!target.active() || target.node().control() == null) {
                continue;
            }
            boolean previous = routing;
            routing = true;
            try {
                target.node()
                        .control()
                        .inputGeometryChanged(target.node(), geometry.asControl(target.node()));
            } finally {
                routing = previous;
            }
        }
    }

    /** 在原失败边界取消本批仍同挂载的参与者。 */
    public void cancelInputFrame(InputFrame frame) {
        domain.checkWrite();
        focusRouter.cancelScopeExit();
        if (frame.cancelled) {
            return;
        }
        frame.cancelled = true;
        Throwable failure = null;
        for (MountHandle target : frame.participants) {
            if (!target.active() || target.node().control() == null) {
                continue;
            }
            boolean previous = routing;
            routing = true;
            try {
                target.node().control().inputFrameCancelled(target.node());
            } catch (RuntimeException | Error next) {
                if (failure == null) {
                    failure = next;
                } else if (next != failure
                        && !Arrays.asList(failure.getSuppressed()).contains(next)) {
                    failure.addSuppressed(next);
                }
            } finally {
                routing = previous;
            }
        }
        frame.participants.clear();
        if (failure instanceof Error) {
            throw (Error) failure;
        }
        if (failure instanceof RuntimeException) {
            throw (RuntimeException) failure;
        }
    }

    /** 同批来源事实齐备后由唯一路由器选择范围；无层直接 runtime 消费仍按逻辑合同。 */
    public void prepareInputGeometry(SceneGeometryView geometry) {
        command();
        boolean changed = inputGeometry != geometry || !inputGeometryReady;
        inputGeometry = Objects.requireNonNull(geometry, "geometry");
        inputGeometryReady = true;
        inputGeometryRevision = geometryRevision;
        if (changed) {
            focusRouter.rangeChanged();
        }
        focusRouter.prepareScopes();
        // 所属层资格必须消费本批输入几何；布局刚返回时尚无首帧层事实。
        scrollObservers.publish(geometry, revision);
        pointerRouter.prepare(geometry);
    }

    // 输入范围与导航资格。

    private void validateCurrentLayerPolicies() {
        if (layerValidationRevision == geometryRevision) {
            return;
        }
        if (hasLayers()) {
            for (SceneNode root : roots) {
                validateLayerPolicies(root, null);
            }
        }
        layerValidationRevision = geometryRevision;
    }

    private SceneLayer.Policy layerPolicy(SceneNode node) {
        return node.control() == null ? null : node.control().layerPolicy(node);
    }

    private void validateLayerPolicies(SceneNode node, SceneNode passive) {
        SceneLayer.Policy policy = layerPolicy(node);
        if (policy != null && policy.participation == SceneLayer.Participation.PASSIVE) {
            passive = node;
        }
        if (passive != null && node.modal()) {
            throw new IllegalArgumentException(
                    "PASSIVE 所属层不能嵌套 modal: layer=" + passive.id() + " node=" + node.id());
        }
        // 合法性属于声明，隐藏或来源无 Entry 不能规避诊断。
        for (SceneNode child : node.children()) {
            validateLayerPolicies(child, passive);
        }
    }

    private boolean hasLayers(SceneNode node) {
        if (layerPolicy(node) != null) {
            return true;
        }
        List<SceneNode> children = node.children();
        for (int i = 0; i < children.size(); i++) {
            if (hasLayers(children.get(i))) {
                return true;
            }
        }
        return false;
    }

    private boolean hasLayers() {
        // 只缓存声明是否包含层；实际输入资格仍逐目标消费唯一几何与逻辑祖先。
        if (layerPresenceRevision != geometryRevision) {
            layersDeclared = false;
            for (SceneNode root : roots) {
                if (hasLayers(root)) {
                    layersDeclared = true;
                    break;
                }
            }
            layerPresenceRevision = geometryRevision;
        }
        return layersDeclared;
    }

    /** 为方向游标提供排列完成且修订匹配的当前几何。 */
    SceneGeometryView navigationGeometry() {
        return inputGeometryReady && inputGeometryRevision == geometryRevision
                ? inputGeometry
                : null;
    }

    boolean scopeFactsReady() {
        return !hasLayers() || inputGeometryReady;
    }

    public boolean interactive(SceneNode node) {
        checkAlive();
        if (!locallyInteractive(node, true)) return false;
        SceneNode modal = activeModal();
        if (modal != null) {
            for (SceneNode cursor = node; cursor != null; cursor = cursor.parent()) {
                if (cursor == modal) {
                    return true;
                }
            }
            return false;
        }
        return true;
    }

    /** 被模态覆盖仍可保留恢复资格，显隐/禁用失活则立即取消；不把隔离当作禁用。 */
    boolean locallyInteractive(SceneNode node) {
        return locallyInteractive(node, false);
    }

    private boolean locallyInteractive(SceneNode node, boolean requireLayerEntry) {
        domain.checkAccess();
        if (!mounts.containsKey(node)) {
            return false;
        }
        for (SceneNode cursor = node; cursor != null; cursor = cursor.parent()) {
            if (!cursor.enabled() || !cursor.visible() || cursor.destroyed()) {
                return false;
            }
            SceneLayer.Policy policy = layerPolicy(cursor);
            if (policy == null) continue;
            if (policy.participation == SceneLayer.Participation.PASSIVE
                    || inputGeometryReady && !inputGeometry.layerSourceAvailable(cursor)) {
                return false;
            }
            // 同一次祖先检查中确认层内目标已定位，恢复资格仍只看局部状态。
            if (requireLayerEntry && (inputGeometry == null
                    || inputGeometryReady && inputGeometry.get(node) == null)) {
                return false;
            }
        }
        return true;
    }

    boolean visibleInTree(SceneNode node) {
        domain.checkAccess();
        if (!mounts.containsKey(node)) {
            return false;
        }
        for (SceneNode cursor = node; cursor != null; cursor = cursor.parent()) {
            if (!cursor.visible()) {
                return false;
            }
        }
        return true;
    }

    private void clearLogicalModal() {
        logicalModal = null;
        logicalModalKnown = false;
    }

    SceneNode activeModal() {
        if (hasLayers()) {
            return inputGeometry == null ? null : inputGeometry.activeModal();
        }
        // 资格与提示对每个控件查询范围；null也是有效结果，不能每次重扫整棵挂载树。
        // 核心第5—6节：声明/成员变化立即结束该事实；无几何时仍按逻辑树求解。
        if (!logicalModalKnown) {
            for (int i = roots.size() - 1; i >= 0; i--) {
                logicalModal = findModal(roots.get(i));
                if (logicalModal != null) {
                    break;
                }
            }
            logicalModalKnown = true;
        }
        return logicalModal;
    }

    private SceneNode findModal(SceneNode node) {
        // 挂载阶段声明树可以含尚未取得token的子节点，它们不能成为有效输入范围。
        if (!mounts.containsKey(node) || !node.visible() || !node.enabled()) {
            return null;
        }
        for (int i = node.children().size() - 1; i >= 0; i--) {
            SceneNode found = findModal(node.children().get(i));
            if (found != null) {
                return found;
            }
        }
        return node.modal() ? node : null;
    }

    /** 复合控件准备同一声明子树的逻辑目标；边界不循环，游标由调用方单次导航拥有。 */
    public SceneFocusTraversal.Cursor beginFocusTraversal(
            SceneNode boundary, SceneNode from, boolean backward) {
        domain.checkWrite();
        checkAlive();
        if (Objects.requireNonNull(boundary, "boundary").runtime() != this) {
            throw new IllegalArgumentException("焦点子树必须已挂载到当前runtime");
        }
        return new SceneLogicalNavigation(
                this, Collections.singletonList(boundary), from, backward, false);
    }

    /** 准备稳定根集合所属子树的方向目标，不循环；游标由调用方的本次导航拥有。 使用当批world几何；已先行搜索的起点所属内层边界不会被外层重新进入。 */
    public SceneFocusTraversal.DirectionalCursor beginDirectionalTraversal(
            List<SceneNode> roots,
            SceneNode from,
            SceneNavigationEvent direction,
            LayoutBox origin) {
        domain.checkWrite();
        checkAlive();
        for (SceneNode root : Objects.requireNonNull(roots, "roots")) {
            if (Objects.requireNonNull(root, "root").runtime() != this) {
                throw new IllegalArgumentException("焦点子树必须已挂载到当前runtime");
            }
        }
        if (!Objects.requireNonNull(direction, "direction").directional()) {
            throw new IllegalArgumentException("需要四方向导航");
        }
        return new SceneSpatialNavigation(
                this,
                roots,
                captureMount(Objects.requireNonNull(from, "from")),
                direction,
                Objects.requireNonNull(origin, "origin"));
    }

    boolean dispatchScopeNavigation(SceneNode node, boolean backward) {
        domain.checkWrite();
        command();
        if (node == null || !interactive(node) || node.control() == null) {
            return false;
        }
        boolean previous = routing;
        routing = true;
        try {
            return node.control().navigateScope(node, backward);
        } finally {
            routing = previous;
        }
    }

    /** 控件的主动显露意图保持当前焦点；后续结算复用正式祖先显露和同一滚动位置。 */
    public void requestInputReveal(SceneNode node) {
        domain.checkWrite();
        checkAlive();
        if (interactive(node)) {
            navigationReveal.request(captureMount(node));
        }
    }

    /** 最终布局后消费一次导航意图；显露复用当前挂载、所属层边界与唯一滚动位置。 */
    public SceneGeometry revealNavigation(
            SceneGeometry geometry, Supplier<SceneGeometry> relayout) {
        domain.checkWrite();
        command();
        return navigationReveal.reveal(geometry, relayout);
    }

    /** 只改变原位置权威；导航的差值与上限来自同批最终几何。 */
    boolean revealScrollPosition(SceneNode node, SceneGeometryView.Entry entry, long delta) {
        ScrollPosition position = scrolling.get(node);
        if (position == null || !mounts.containsKey(node)) {
            return false;
        }
        int next =
                (int)
                        Math.max(
                                0L,
                                Math.min(entry.scrollMaximum, (long) entry.scrollOffset + delta));
        if (next == position.value) {
            return false;
        }
        position.value = next;
        position.intentRevision++;
        invalidateArrangement(node);
        return true;
    }

    // 键盘、编辑与组字。

    public AutoCloseable bindShortcuts(
            SceneNode anchor, SceneShortcut.Scope scope, SceneShortcut... entries) {
        domain.checkWrite();
        checkAlive();
        return shortcuts.bind(anchor, scope, entries);
    }

    /** 提供 Space 按压呈现，与指针按压共同驱动控件外观。 */
    public ReadableSignal<SceneNode> keyboardPressedTarget() {
        return keyboardPressed::get;
    }

    public boolean pressed(SceneNode node) {
        domain.checkAccess();
        return pointerRouter.pressed(node) || keyboardPressed.get() == node;
    }

    /** 未被编辑或命令消费的Space，复用原有限许可追踪实际焦点与范围。 */
    public SceneKeyContinuation beginKeyPress(
            MountHandle target, SceneFocusRouter.RangeHandle range) {
        domain.checkWrite();
        command();
        if (target == null
                || !target.active()
                || !range.current()
                || focusRouter.focused().get() != target.node()
                || !interactive(target.node())
                || target.node().clickAction() == null) {
            return null;
        }
        focusRouter.keyboardInput();
        Owner scope = owner.child();
        scope.own(
                () -> {
                    if (keyboardPressed.get() == target.node()) {
                        keyboardPressed.set(null);
                        invalidatePaint();
                    }
                });
        SceneEditContinuation action =
                new SceneEditContinuation() {
                    public boolean accepts(SceneNode actual) {
                        return actual == target.node() && actual.clickAction() != null;
                    }

                    public boolean repeat(SceneEditEvent event) {
                        return true;
                    }
                };
        SceneKeyContinuation held = null;
        try {
            held =
                    new SceneKeyContinuation(
                            this,
                            target.node(),
                            range,
                            action,
                            SceneEditEvent.Command.ACTIVATE_ONLY,
                            scope,
                            () -> {
                                // 结束按压的Signal也可改变焦点，激活前再次核验原联系。
                                if (target.active()
                                        && range.current()
                                        && focusRouter.focused().get() == target.node()
                                        && interactive(target.node())) {
                                    dispatchClick(target.node());
                                }
                            });
            keyContinuations.add(held);
            held.refresh();
            keyboardPressed.set(target.node());
            invalidatePaint();
            return held;
        } catch (RuntimeException | Error failure) {
            try {
                if (held != null) {
                    held.close();
                } else {
                    scope.dispose();
                }
            } catch (RuntimeException | Error cleanup) {
                if (cleanup != failure) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }

    public KeyResult dispatchKeyEdit(SceneKeyEvent event) {
        return dispatchKeyEdit(event, null);
    }

    /** KEY首段可取得实际消费方许可；旧入口不登记续段。 */
    public KeyResult dispatchKeyEdit(
            SceneKeyEvent event, Consumer<SceneKeyContinuation> continuation) {
        domain.checkWrite();
        command();
        if (event.phase != SceneKeyEvent.Phase.DOWN) {
            return KeyResult.RESERVED;
        }
        if (event.key == SceneKey.ESCAPE) {
            return event.repeat || dispatchEscape() ? KeyResult.RESERVED : KeyResult.IGNORED;
        }
        if ((event.applicationChord() || SceneKeyInterpreter.navigation(event) != null)
                && composition.reservesShortcut()) {
            return KeyResult.RESERVED;
        }
        SceneEditEvent edit = SceneKeyInterpreter.edit(event);
        return edit != null && dispatchEdit(edit, continuation)
                ? KeyResult.EDITED
                : KeyResult.IGNORED;
    }

    /** 调用者已准备Effect后的当前范围；命令动作受同一routing写入保护。 */
    public boolean dispatchKeyCommand(SceneKeyEvent event) {
        domain.checkWrite();
        command();
        if (event.phase != SceneKeyEvent.Phase.DOWN) {
            return true;
        }
        if (composition.reservesShortcut()) {
            return true;
        }
        SceneNode focused = focusRouter.focused().get();
        if (event.textKey()
                && focused != null
                && focused.control() != null
                && (focused.control() instanceof SceneCompositionTarget
                        || domain.readOnly(() -> focused.control().acceptsTextInput(focused)))) {
            return true;
        }
        boolean previous = routing;
        routing = true;
        try {
            return shortcuts.dispatch(event);
        } finally {
            routing = previous;
        }
    }

    public boolean dispatchEdit(SceneEditEvent event) {
        return dispatchEdit(event, null);
    }

    private boolean dispatchEdit(
            SceneEditEvent event, Consumer<SceneKeyContinuation> continuation) {
        domain.checkWrite();
        command();
        composition.revalidate();
        SceneNode focused = focusRouter.focused().get(), node = focused;
        if (event.compositionSource != null) {
            node = composition.target(event, node);
            if (node == null) {
                return true;
            }
        } else {
            node = editTarget(node, event);
        }
        SceneFocusRouter.RangeHandle range =
                continuation == null ? null : focusRouter.captureRange();
        return dispatchTargetEdit(node, focused, event, range, continuation);
    }

    /** 普通命令沿复合控件选择消费目标；带来源组字直接使用原编辑联系。 */
    private SceneNode editTarget(SceneNode focused, SceneEditEvent event) {
        if (focused == null || !interactive(focused)) {
            return null;
        }
        for (SceneNode ancestor = focused.parent();
                ancestor != null;
                ancestor = ancestor.parent()) {
            SceneNode candidate = ancestor;
            if (interactive(candidate)
                    && candidate.control() != null
                    && domain.readOnly(
                            () -> candidate.control().editActivator(candidate, focused, event))) {
                return candidate;
            }
        }
        return focused;
    }

    private boolean dispatchTargetEdit(
            SceneNode node,
            SceneNode focused,
            SceneEditEvent event,
            SceneFocusRouter.RangeHandle range,
            Consumer<SceneKeyContinuation> continuation) {
        if (node == null || !interactive(node)) {
            return false;
        }
        if (node.control() != null) {
            focusRouter.keyboardInput();
        }
        boolean previous = routing;
        routing = true;
        try {
            boolean consumed =
                    node.control() != null
                            && dispatchConsumerEdit(
                                    node, focused, event, false, range, continuation);
            // 保留原焦点而非重新选出的目标；无control只是未消费，普通可聚焦Node仍可由所属行为接续。
            boolean fallbackInput =
                    event.command != null
                            || !event.compositionEvent
                                    && !event.composing
                                    && event.text != null
                                    && !event.text.isEmpty()
                                    && !composition.reservesShortcut();
            if (!consumed
                    && event.compositionSource == null
                    && fallbackInput
                    && focused != null
                    && focusRouter.focused().get() == focused
                    && interactive(focused)) {
                consumed = dispatchFallbackEdit(focused, event, range, continuation);
            }
            if (consumed && node.control() == null) {
                focusRouter.keyboardInput();
            }
            if (event.command == SceneEditEvent.Command.ESCAPE && consumed) {
                composition.invalidate(null);
            }
            return consumed;
        } finally {
            try {
                composition.finish(event);
            } finally {
                routing = previous;
            }
        }
    }

    /** 回退始终沿原焦点的祖先接续，焦点或交互资格变化后停止传播。 */
    private boolean dispatchFallbackEdit(
            SceneNode focused,
            SceneEditEvent event,
            SceneFocusRouter.RangeHandle range,
            Consumer<SceneKeyContinuation> continuation) {
        for (SceneNode ancestor = focused.parent();
                ancestor != null;
                ancestor = ancestor.parent()) {
            if (interactive(ancestor)
                    && ancestor.control() != null
                    && dispatchConsumerEdit(ancestor, focused, event, true, range, continuation)) {
                return true;
            }
            if (focusRouter.focused().get() != focused || !interactive(focused)) {
                break;
            }
        }
        return false;
    }

    private boolean dispatchConsumerEdit(
            SceneNode consumer,
            SceneNode focused,
            SceneEditEvent event,
            boolean fallback,
            SceneFocusRouter.RangeHandle range,
            Consumer<SceneKeyContinuation> capture) {
        SceneKeyContinuation held = null;
        try {
            if (capture != null && event.command != null && event.compositionSource == null) {
                SceneEditContinuation action =
                        domain.readOnly(
                                () ->
                                        consumer.control()
                                                .editContinuation(consumer, focused, event));
                if (action != null) {
                    held =
                            new SceneKeyContinuation(
                                    this, consumer, range, action, event.command, owner.child());
                    keyContinuations.add(held);
                    held.refresh();
                }
            }
            SceneGeometryView local =
                    inputGeometry == null ? null : inputGeometry.asControl(consumer);
            boolean consumed =
                    fallback
                            ? consumer.control().editFallback(consumer, focused, event, local)
                            : consumer.control().edit(consumer, event, local);
            if (consumed && held != null) {
                capture.accept(held);
                held = null;
            }
            return consumed;
        } finally {
            if (held != null) {
                held.close();
            }
        }
    }

    void forgetKeyContinuation(SceneKeyContinuation held) {
        keyContinuations.remove(held);
    }

    Throwable keyFocusChanged(SceneNode actual) {
        Throwable failure = null;
        for (SceneKeyContinuation held : new ArrayList<>(keyContinuations)) {
            try {
                held.focusChanged(actual);
            } catch (RuntimeException | Error error) {
                failure = collectFailure(failure, error);
            }
        }
        return failure;
    }

    boolean continueKeyEdit(SceneEditContinuation action, SceneEditEvent event) {
        domain.checkWrite();
        command();
        if (composition.reservesShortcut()) {
            return false;
        }
        boolean previous = routing;
        routing = true;
        try {
            focusRouter.keyboardInput();
            return action.repeat(event);
        } finally {
            routing = previous;
        }
    }

    /** 焦点离开或只读资格生效时结束组字联系，独立草稿仍归业务持有。 */
    public void invalidateComposition(SceneNode target) {
        composition.invalidate(target);
    }

    /** 核验已有联系；同范围合法移动不改变挂载或基线身份。 */
    void revalidateComposition() {
        composition.revalidate();
    }

    /**
     * spec6.1：当前模态先处理，未消费才进入页面策略。调用前结算声明； 页面采用与初始焦点相同的首个非模态根，后台模态不接收本事件。
     * 本接口只返回消费结果，宿主fallback由管线在Effects成功后执行。
     */
    public boolean dispatchEscape() {
        domain.checkWrite();
        command();
        if (pointerRouter.cancelOnEscape()) {
            return true;
        }
        if (dispatchEdit(
                club.heiqi.uilib.ui.scene.input.SceneEditEvent.command(
                        club.heiqi.uilib.ui.scene.input.SceneEditEvent.Command.ESCAPE,
                        false,
                        null))) {
            return true;
        }
        if (tooltips.dismiss()) {
            return true;
        }
        SceneNode modal = activeModal();
        if (modal != null && locallyInteractive(modal) && escape(modal)) {
            return true;
        }
        for (SceneNode root : roots) {
            if (!root.modal()) {
                return locallyInteractive(root) && escape(root);
            }
        }
        return false;
    }

    private boolean escape(SceneNode node) {
        if (node.escapeAction() == null) {
            return false;
        }
        routing = true;
        try {
            return node.escapeAction().getAsBoolean();
        } finally {
            routing = false;
        }
    }

    // 指针路由与业务激活。

    void dispatchControlFocus(SceneNode node, boolean focused, boolean eligible) {
        domain.checkWrite();
        if (node.control() == null) {
            return;
        }
        boolean previous = routing;
        routing = true;
        try {
            node.control().focusChanged(node, focused, eligible);
        } finally {
            routing = previous;
        }
    }

    void prepareControlPointerRelease(
            SceneNode node, ScenePointerEvent event, SceneGeometryView geometry) {
        command();
        if (!interactive(node) || node.control() == null) {
            return;
        }
        boolean previous = routing;
        routing = true;
        try {
            node.control()
                    .preparePointerRelease(
                            node, event.in(geometry.asControl(node)), geometry.asControl(node));
        } finally {
            routing = previous;
        }
    }

    void dispatchControlPointer(
            SceneNode node, ScenePointerEvent event, SceneGeometryView geometry) {
        command();
        if (!pointerRouter.captureInteractive(node) || node.control() == null) {
            return;
        }
        routing = true;
        try {
            node.control()
                    .pointer(node, event.in(geometry.asControl(node)), geometry.asControl(node));
        } finally {
            routing = false;
        }
    }

    void dispatchControlHover(SceneNode node, ScenePointerEvent event, SceneGeometryView geometry) {
        command();
        if (!interactive(node) || node.control() == null) return;
        boolean previous = routing;
        routing = true;
        try {
            SceneGeometryView local = geometry.asControl(node);
            node.control().pointerHover(node, event.in(local), local);
        } finally {
            routing = previous;
        }
    }

    /** 对原目标执行捕获取消清理，并沿 routing 边界保护挂载声明。 */
    void dispatchControlCaptureLost(SceneNode node) {
        domain.checkWrite();
        if (node.control() == null) {
            return;
        }
        boolean previous = routing;
        routing = true;
        try {
            node.control().captureLost(node);
        } finally {
            routing = previous;
        }
    }

    SceneScrollResult dispatchControlScroll(
            SceneNode node, ScenePointerEvent event, SceneGeometryView geometry) {
        command();
        if (!interactive(node) || node.control() == null || !node.control().scrollableContent()) {
            return SceneScrollResult.IGNORED;
        }
        long previousGeometry = geometryRevision;
        SceneScrollResult result;
        routing = true;
        try {
            result =
                    node.control()
                            .scrollResult(
                                    node,
                                    event.in(geometry.asControl(node)),
                                    geometry.asControl(node));
        } finally {
            routing = false;
        }
        // 滚动只更新视图位置；唯一分发负责发布同代几何，保留不变的字体与内容度量。
        if (result.viewChanged && geometryRevision == previousGeometry) {
            invalidateArrangement(node);
        }
        return result;
    }

    /** 激活已知逻辑目标，要求指针空闲且目标属于当前有效挂载与输入范围；物理输入经帧管线递交。 */
    public void dispatchClick(SceneNode node) {
        command();
        if (!pointerRouter.idle()) {
            return;
        }
        invokeClick(node);
    }

    // 只有同包唯一router可在UP时激活第一owner；第二键仍按下不影响第一owner正常结束。
    void dispatchPointerClick(SceneNode node) {
        command();
        if (!interactive(node) || node.clickAction() == null) {
            return;
        }
        if (node.clickFocus() && node.focusable()) {
            focusRouter.request(captureMount(node));
        }
        invokeClick(node);
    }

    boolean pointerTargetValid(SceneNode node, Object target) {
        domain.checkAccess();
        return target == node
                ? node.clickAction() != null
                : node.control() != null && node.control().pointerTargetValid(node, target);
    }

    void dispatchPointerTarget(SceneNode node, Object target) {
        command();
        if (!interactive(node) || !pointerTargetValid(node, target)) {
            return;
        }
        if (target == node) {
            dispatchPointerClick(node);
            return;
        }
        routing = true;
        try {
            node.control().activatePointer(node, target);
        } finally {
            routing = false;
        }
    }

    // 此处执行目标业务动作，焦点策略由各输入入口协调。
    private void invokeClick(SceneNode node) {
        if (!interactive(node) || node.clickAction() == null) {
            return;
        }
        routing = true;
        try {
            node.clickAction().run();
        } finally {
            routing = false;
        }
    }

    // 滚动位置与同批几何观察。

    /** 为只读几何消费者提供本域已发布的输入偏好。 */
    public int scrollStep() {
        return scrollStep;
    }

    public void scrollStep(ReadableSignal<Integer> source) {
        command();
        Objects.requireNonNull(source, "滚轮距离来源");
        int initial = source.get();
        if (!ScrollConfiguration.validStep(initial)) {
            throw new IllegalArgumentException("滚轮距离必须为正");
        }
        if (scrollStepBinding != null) {
            scrollStepBinding.close();
        }
        scrollStep = initial;
        scrollStepBinding = owner.child();
        domain.effect(
                scrollStepBinding,
                () -> {
                    int next = source.get();
                    if (!ScrollConfiguration.validStep(next)) {
                        throw new IllegalArgumentException("滚轮距离必须为正");
                    }
                    scrollStep = next;
                });
    }

    /** 为只读布局提供当前滚动偏移。 */
    public int scrollOffset(SceneNode node) {
        checkAlive();
        ScrollPosition position = scrolling.get(node);
        return position == null || position.declaration != node.scrollOffset()
                ? node.scrollOffset()
                : position.value;
    }

    /** 显式位置意图的代际；布局限制本身不递增，用于按需内容判断是否仍可落实锚定。 */
    public long scrollIntentRevision(SceneNode node) {
        domain.checkAccess();
        ScrollPosition position = scrolling.get(node);
        return position == null ? 0 : position.intentRevision;
    }

    /** 呈现扩展按原位置意图代际校正几何，新输入生效后旧校正失效。 校正仅更新呈现位置，输入与焦点继续由原路由管理。 */
    public boolean correctScrollPosition(SceneNode node, long expectedIntent, int pixels) {
        domain.checkWrite();
        checkAlive();
        ScrollPosition position = scrolling.get(node);
        if (position == null
                || !mounts.containsKey(node)
                || position.intentRevision != expectedIntent) {
            return false;
        }
        int next = Math.max(0, Math.min(position.maximum, pixels));
        if (next != position.value) {
            position.value = next;
            invalidateArrangement(node);
        }
        return true;
    }

    /** 从最终几何发布滚动范围，内容或窗口变化后立即将偏移限制到合法范围。 */
    public void prepareScrollPositions(SceneGeometryView geometry) {
        command();
        for (SceneGeometryView.Entry entry : geometry.ordered()) {
            if (!entry.node.scrollable() || !mounts.containsKey(entry.node)) {
                continue;
            }
            ScrollPosition position =
                    scrolling.computeIfAbsent(entry.node, ignored -> new ScrollPosition());
            if (position.declaration != entry.node.scrollOffset()) {
                position.intentRevision++;
            }
            position.declaration = entry.node.scrollOffset();
            position.value = entry.scrollOffset;
            position.maximum = entry.scrollMaximum;
            scrollMotions.range(entry.node, entry);
        }
    }

    /** 同批轴向内容事实，专用控件优先，普通Node继续消费原ScrollPosition。 */
    public SceneScrollViewport.Snapshot scrollSnapshot(
            SceneNode node, SceneNode.Axis axis, SceneGeometryView geometry) {
        domain.checkAccess();
        checkAlive();
        if (!interactive(node)) {
            return null;
        }
        return scrollLayoutSnapshot(node, axis, geometry);
    }

    /** 同批定位的纯事实；输入资格只由外层scrollSnapshot检查。 */
    public SceneScrollViewport.Snapshot scrollLayoutSnapshot(
            SceneNode node, SceneNode.Axis axis, SceneGeometryView geometry) {
        domain.checkAccess();
        checkAlive();
        if (geometry == null) {
            return null;
        }
        SceneGeometryView local = geometry.asControl(node);
        SceneGeometryView.Entry entry = local.get(node);
        if (entry == null) {
            return null;
        }
        SceneScrollViewport.Snapshot own =
                node.control() == null ? null : node.control().scrollViewport(node, axis, local);
        if (own == null) {
            if (!node.scrollable() || node.axis() != axis) {
                return null;
            }
            int padding = node.padding();
            LayoutBox contentWindow =
                    new LayoutBox(
                            entry.box.x + padding,
                            entry.box.y + padding,
                            Math.max(0, entry.box.width - padding * 2),
                            Math.max(0, entry.box.height - padding * 2));
            own =
                    new SceneScrollViewport.Snapshot(
                            contentWindow,
                            entry.clip,
                            entry.scrollOffset,
                            entry.scrollMaximum,
                            axis == SceneNode.Axis.ROW ? entry.box.width : entry.box.height);
        }
        SceneTransform inverse = geometry.coordinateTransform().inverse();
        if (inverse == null) {
            return own;
        }
        SceneTransform relative = inverse.multiply(entry.transform);
        if (relative.identity()) {
            return own;
        }
        LayoutBox box = own.box, clip = own.clip;
        box =
                SceneGeometryView.bounds(
                        SceneMesh.rectangle(box.x, box.y, box.width, box.height)
                                .transformed(relative));
        if (clip != null) {
            clip =
                    SceneGeometryView.bounds(
                            SceneMesh.rectangle(clip.x, clip.y, clip.width, clip.height)
                                    .transformed(relative));
        }
        return new SceneScrollViewport.Snapshot(box, clip, own.offset, own.maximum, own.extent);
    }

    /** 按原位置所有者的当前偏移计算绝对位置差值。 */
    public int scrollToPixels(SceneNode node, SceneNode.Axis axis, int offset) {
        domain.checkWrite();
        checkAlive();
        SceneScrollViewport.Snapshot view = scrollSnapshot(node, axis, inputGeometry);
        if (view == null) {
            return 0;
        }
        boolean specialized =
                node.control() != null
                        && node.control().scrollViewport(node, axis, inputGeometry.asControl(node))
                                != null;
        int current = specialized ? view.offset : scrollOffset(node);
        int applied =
                scrollByPixels(node, axis, Math.max(0, Math.min(view.maximum, offset)) - current);
        if (node.control() != null && interactive(node)) {
            boolean previous = routing;
            routing = true;
            try {
                node.control().scrollPositionRequested(node, axis, offset, view);
            } finally {
                routing = previous;
            }
        }
        return applied;
    }

    /** 通过专用视口的像素移动能力更新位置，实际变化使排列失效。 */
    public int scrollByPixels(SceneNode node, SceneNode.Axis axis, int pixels) {
        domain.checkWrite();
        checkAlive();
        if (!interactive(node) || inputGeometry == null) {
            return 0;
        }
        if (node.control() == null
                || node.control().scrollViewport(node, axis, inputGeometry.asControl(node))
                        == null) {
            return node.axis() == axis ? scrollByPixels(node, pixels) : 0;
        }
        boolean previousRouting = routing;
        int applied;
        routing = true;
        try {
            applied =
                    node.control()
                            .scrollByPixels(node, axis, pixels, inputGeometry.asControl(node));
        } finally {
            routing = previousRouting;
        }
        if (applied != 0) {
            invalidateArrangement(node);
        }
        return applied;
    }

    /** 按像素更新当前视图位置并返回实际生效量；业务 wheel 回调由滚轮入口负责。 */
    public int scrollByPixels(SceneNode node, int pixels) {
        domain.checkWrite();
        checkAlive();
        if (!node.scrollable() || !interactive(node)) {
            return 0;
        }
        ScrollPosition position = scrolling.get(node);
        if (position == null) {
            return 0;
        }
        int next = (int) Math.max(0L, Math.min(position.maximum, (long) position.value + pixels));
        int applied = next - position.value;
        if (applied != 0) {
            position.value = next;
            position.intentRevision++;
            invalidateArrangement(node);
        }
        return applied;
    }

    public void dispatchScroll(SceneNode node, int delta) {
        tryDispatchScroll(node, delta);
    }

    /** 返回本层是否实际消费，供唯一 pointer router 在边界沿逻辑祖先接续。 */
    boolean tryDispatchScroll(SceneNode node, int delta) {
        command();
        if (!interactive(node)) {
            return false;
        }
        boolean consumed = false;
        if (node.scrollable()
                && (node.control() == null || node.control().scrollsWithWheel(node))) {
            ScrollPosition position = scrolling.get(node);
            if (position != null) {
                int next =
                        (int)
                                Math.max(
                                        0L,
                                        Math.min(
                                                position.maximum,
                                                (long) position.value
                                                        - (long) delta * node.scrollStep()));
                if (next != position.value) {
                    position.value = next;
                    position.intentRevision++;
                    invalidateArrangement(node);
                    consumed = true;
                }
            }
        }
        if (node.scrollAction() == null) {
            return consumed;
        }
        routing = true;
        try {
            node.scrollAction().accept(delta);
            return true;
        } finally {
            routing = false;
        }
    }

    /** 挂载扩展观察已发布的滚动事实；回调仅更新呈现，释放责任归观察者的挂载 Owner。 null 表示视口当前缺少可交互几何或滚动声明，后续变化由共同几何发布。 */
    public AutoCloseable observeScroll(
            SceneNode viewport, Consumer<SceneGeometryView.Entry> changed) {
        domain.checkWrite();
        checkAlive();
        Objects.requireNonNull(viewport, "viewport");
        Objects.requireNonNull(changed, "changed");
        SceneGeometryView.Entry current =
                inputGeometryReady
                                && inputGeometry != null
                                && viewport.scrollable()
                                && interactive(viewport)
                        ? inputGeometry.get(viewport)
                        : null;
        AutoCloseable observation =
                scrollObservers.observe(
                        current,
                        geometry ->
                                viewport.scrollable() && interactive(viewport)
                                        ? geometry.get(viewport)
                                        : null,
                        (left, right) ->
                                left.scrollOffset == right.scrollOffset
                                        && left.scrollMaximum == right.scrollMaximum
                                        && left.box.width == right.box.width
                                        && left.box.height == right.box.height,
                        changed);
        return () -> {
            domain.checkWrite();
            observation.close();
        };
    }

    public AutoCloseable observeScroll(
            SceneScrollViewport viewport, Consumer<SceneScrollViewport.Snapshot> changed) {
        domain.checkWrite();
        checkAlive();
        AutoCloseable observation =
                scrollObservers.observe(
                        inputGeometryReady ? viewport.snapshot(inputGeometry) : null,
                        viewport::snapshot,
                        SceneScrollViewport.Snapshot::sameRange,
                        changed);
        return () -> {
            domain.checkWrite();
            observation.close();
        };
    }

    /** 挂载扩展观察同批有效几何；只发布呈现意图，实际树更新仍在声明结算中完成。 无本批几何时提供null；禁用/模态覆盖不停止内容呈现，输入资格仍由路由核验。 */
    public AutoCloseable observeGeometry(SceneNode node, Consumer<SceneGeometryView> changed) {
        domain.checkWrite();
        checkAlive();
        Function<SceneGeometryView, SceneGeometryView> read =
                geometry -> geometry != null && geometry.get(node) != null ? geometry : null;
        AutoCloseable observation =
                scrollObservers.observe(
                        inputGeometryReady ? read.apply(inputGeometry) : null,
                        read,
                        (left, right) -> left == right,
                        Objects.requireNonNull(changed, "changed"));
        return () -> {
            domain.checkWrite();
            observation.close();
        };
    }

    /** 同一视口的新输入接管暂态呈现；所属挂载负责释放，位置与范围发布不触发。 */
    public AutoCloseable observeScrollInput(SceneScrollViewport viewport, Runnable takeover) {
        domain.checkWrite();
        checkAlive();
        if (!Objects.requireNonNull(viewport, "viewport").belongsTo(this)) {
            throw new IllegalArgumentException("滚动输入观察运行时与视口不同");
        }
        AutoCloseable observation =
                scrollObservers.observeInput(
                        scrollMotionViewport(viewport.node()),
                        Objects.requireNonNull(takeover, "takeover"));
        return () -> {
            domain.checkWrite();
            observation.close();
        };
    }

    // 滚动装饰与暂态呈现。

    /** 页面主题投影进入默认条，原有页面无需另行声明条。 */
    public void scrollbarTheme(ReadableSignal<SceneTheme> theme) {
        domain.checkWrite();
        scrollDecorations.theme(Objects.requireNonNull(theme, "theme"));
    }

    public List<SceneNode> scrollDecorations(SceneNode host) {
        domain.checkAccess();
        List<SceneNode> bars = scrollDecorations.nodes(host);
        return bars.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(bars);
    }

    public boolean hasExplicitScrollbar(SceneNode host, SceneNode.Axis axis) {
        domain.checkAccess();
        return scrollDecorations.claimed(host, axis);
    }

    public AutoCloseable claimScrollbar(SceneScrollViewport viewport) {
        domain.checkWrite();
        return scrollDecorations.claim(viewport);
    }

    void invalidateScrollDecorations() {
        invalidateArrangement();
    }

    void mountScrollDecoration(SceneNode host, SceneNode bar) {
        bar.frameworkDecorationParent(this, host);
        mountSubtree(bar, mounts.get(host).owner);
    }

    void releaseScrollDecoration(SceneNode bar) {
        Mount mount = mounts.get(bar);
        try {
            if (mount != null) {
                mount.owner.dispose();
            }
        } finally {
            releaseSubtree(bar);
            bar.frameworkDecorationParent(this, null);
            bar.destroy();
        }
    }

    /** 作用域悬停仍由正式HoverBinding更新，装饰卸载移除同一订阅。 */
    public AutoCloseable observeScrollHover(SceneNode host, Consumer<Boolean> changed) {
        Mount mount = mounts.get(host);
        BindingActivation active =
                NodeBinding.hoverWithin(0, (node, inside) -> changed.accept(inside))
                        .activate(this, host, mount.owner);
        mount.bindings.add(active);
        dirtyBindings.add(host);
        return () -> {
            mount.bindings.remove(active);
            active.close();
        };
    }

    void configureScrollMotion(SceneNode node, ScrollMotionOptions options) {
        scrollMotions.configure(node, options);
    }

    void removeScrollMotion(SceneNode node) {
        scrollMotions.remove(node);
    }

    public int scrollPresentationOffset(SceneNode node) {
        return scrollMotions.offset(node);
    }

    void cancelScrollMotions() {
        cancelScrollPresentation(null);
    }

    private SceneNode scrollMotionViewport(SceneNode node) {
        return node.control() == null
                ? node
                : domain.readOnly(() -> node.control().scrollMotionViewport(node));
    }

    void endScrollMotionSequence(SceneNode node) {
        scrollMotions.endSequence(scrollMotionViewport(node));
    }

    void cancelScrollMotion(SceneNode node) {
        cancelScrollPresentation(scrollMotionViewport(node));
    }

    /** 逐项取消两类所属呈现，保留首错并继续释放滚动资源。 */
    private void cancelScrollPresentation(SceneNode viewport) {
        Throwable failure = null;
        try {
            if (viewport == null) {
                scrollMotions.cancelAll();
            } else {
                scrollMotions.cancel(viewport, true);
            }
        } catch (RuntimeException | Error next) {
            failure = next;
        }
        try {
            scrollObservers.input(viewport);
        } catch (RuntimeException | Error next) {
            if (failure == null) {
                failure = next;
            } else if (next != failure && !Arrays.asList(failure.getSuppressed()).contains(next)) {
                failure.addSuppressed(next);
            }
        }
        if (failure instanceof Error) {
            throw (Error) failure;
        }
        if (failure instanceof RuntimeException) {
            throw (RuntimeException) failure;
        }
    }

    void scrollMotionInput(SceneNode node, ScenePointerEvent event) {
        scrollMotions.input(scrollMotionViewport(node), event);
    }

    void scrollMotionRelease(SceneNode node, ScenePointerEvent event) {
        scrollMotions.release(scrollMotionViewport(node), event);
    }

    boolean scrollMotionBoundary(SceneNode node, ScenePointerEvent event) {
        return scrollMotions.boundary(scrollMotionViewport(node), event);
    }

    // 动效策略与挂载呈现。

    public ReadableSignal<MotionPolicy> motionPolicy() {
        return motionPolicy;
    }

    /** 页面挂载域持有动效策略来源，宿主偏好通过同一声明接入。 */
    public void motionPolicy(ReadableSignal<MotionPolicy> source) {
        command();
        Objects.requireNonNull(source, "动效限制来源");
        if (motionPolicySource != null) {
            motionPolicySource.close();
        }
        motionPolicySource =
                domain.observe(
                        owner,
                        () -> motionPolicy.set(Objects.requireNonNull(source.get(), "动效限制")),
                        () -> motionPolicyDirty = true);
        motionPolicyDirty = true;
    }

    AutoCloseable claimMotion(SceneNode node, Object channel, Object driver) {
        Map<Object, Object> channels =
                motionChannels.computeIfAbsent(node, ignored -> new HashMap<>());
        if (channels.putIfAbsent(channel, driver) != null) {
            throw new IllegalArgumentException("重复运动通道: node=" + node.id() + " channel=" + channel);
        }
        return () -> {
            channels.remove(channel, driver);
            if (channels.isEmpty()) {
                motionChannels.remove(node);
            }
        };
    }

    /** 框架扩展轨迹使用页面统一时钟，停止时移出推进集合。 */
    public AutoCloseable animate(LongPredicate step) {
        domain.checkWrite();
        SceneTransitions.Step active = step::test;
        transitions.start(active);
        return () -> transitions.stop(active);
    }

    SceneTransitions transitions() {
        return transitions;
    }

    BindingActivation bindEntrance(
            SceneNode node, ReadableSignal<EntranceOptions> source, Owner owner) {
        return entrances.bind(node, source, owner);
    }

    /** 挂载入场层独立保存呈现值，供共同几何与绘制组合。 */
    public SceneTransform entranceTransform(SceneNode node) {
        return entrances.transform(node);
    }

    public float entranceOpacity(SceneNode node) {
        return entrances.opacity(node);
    }

    void declarePresence(SceneNode node, boolean present, PresenceOptions options) {
        presence.declare(node, present, options);
    }

    void removePresence(SceneNode node) {
        presence.removeVisibility(node);
    }

    AutoCloseable registerPresenceSource(SceneNode parent, Object scope) {
        return presence.registerSource(parent, scope);
    }

    public float presenceOpacity(SceneNode node) {
        return presence.opacity(node);
    }

    public List<SceneNode> presenceCaptureNodes() {
        return presence.captureNodes();
    }

    public void capturePresencePaint(
            Map<SceneNode, PresencePaint> plans, SceneGeometryView geometry) {
        presence.captured(plans, geometry);
    }

    public PaintPlan retainedPresencePaint(SceneGeometryView geometry) {
        return presence.paint(geometry);
    }

    boolean configureLayoutMotion(SceneNode node, boolean size, MotionSpec spec) {
        checkMutation();
        layoutMotions.configure(node, size, spec);
        return true;
    }

    void removeLayoutMotion(SceneNode node, boolean size) {
        layoutMotions.remove(node, size);
    }

    public boolean hasLayoutMotion() {
        return layoutMotions.declared();
    }

    public boolean prepareLayoutSizes(SceneGeometryView target) {
        return layoutMotions.prepareSizes(target);
    }

    public boolean prepareLayoutPositions(SceneGeometryView current) {
        return layoutMotions.preparePositions(current);
    }

    public SceneLayoutPresentation layoutPresentation(boolean positions) {
        return layoutMotions.presentation(positions);
    }

    public void publishLayoutGeometry(SceneGeometryView current) {
        layoutMotions.published(current);
    }

    // 语义发布与动作协调。

    public BindingActivation bindSemantics(SceneNode node, ReadableSignal<SceneSemantics> source) {
        domain.checkWrite();
        return semantics.bind(node, source, false);
    }

    public BindingActivation bindDefaultSemantics(
            SceneNode node, ReadableSignal<SceneSemantics> source) {
        domain.checkWrite();
        return semantics.bind(node, source, true);
    }

    /** 绘制读取正式语义阶段已准备并核验挂载的焦点目标。 */
    public SceneNode semanticFocusTarget(SceneNode node) {
        domain.checkAccess();
        return semantics.preparedFocusTarget(node);
    }

    public SceneSemanticSnapshot semanticSnapshot(SceneGeometryView geometry) {
        domain.checkWrite();
        return semantics.publish(geometry);
    }

    public SceneSemanticSnapshot clearSemantics() {
        domain.checkWrite();
        return semantics.clear();
    }

    public boolean dispatchSemantic(SceneSemanticRequest request, SceneGeometryView geometry) {
        command();
        return semantics.dispatch(request, geometry);
    }

    boolean semanticCompositionActive(SceneNode target) {
        return composition.activeFor(target);
    }

    boolean invokeSemanticAction(SceneNode node, SceneSemanticRequest request) {
        if ((request.action == SceneSemantics.Action.ACTIVATE
                        || request.action == SceneSemantics.Action.SELECT)
                && !pointerRouter.idle()) {
            return false;
        }
        boolean previous = routing;
        routing = true;
        try {
            if (node.control() != null && node.control().semanticAction(node, request)) {
                return true;
            }
        } finally {
            routing = previous;
        }
        if (request.action == SceneSemantics.Action.ACTIVATE
                || request.action == SceneSemantics.Action.SELECT) {
            if (node.clickAction() == null || !pointerRouter.idle()) {
                return false;
            }
            dispatchClick(node);
            return true;
        }
        return false;
    }

    // 被动提示准备与绘制。

    SceneTooltipCoordinator tooltips() {
        return tooltips;
    }

    /** 正式几何与文本齐备后准备被动提示，绘制消费已准备结果。 */
    public void prepareTooltips(SceneGeometryView geometry, SceneTextMeasurer text, long metrics) {
        tooltips.prepare(geometry, text, metrics);
    }

    public void paintTooltip(SceneNode source, PaintPlanBuilder target) {
        tooltips.paint(source, target);
    }

    // 检查记录与快照。

    Owner inspectionOwner() {
        return owner;
    }

    SceneSemanticId inspectionId(SceneNode node) {
        return node == null ? null : semantics.id(node);
    }

    public void inspectionRecording(ReadableSignal<Boolean> source) {
        command();
        inspection.recording(Objects.requireNonNull(source, "检查记录来源"));
    }

    public void inspectionBegin() {
        inspection.begin();
    }

    public void inspectionEnd(boolean success, long generation) {
        inspection.end(success, generation);
    }

    public void inspectionMeasured() {
        inspection.measured();
    }

    public void inspectionArranged() {
        inspection.arranged();
    }

    public void inspectionPaintCollected() {
        inspection.collected();
    }

    public void inspectionReason(SceneNode source, SceneInspectionSnapshot.Category category) {
        inspection.record(source, category);
    }

    public SceneInspectionSnapshot inspect(ScenePresentation presentation, long metrics) {
        domain.checkAccess();
        return domain.readOnly(() -> inspection.snapshot(presentation, metrics));
    }

    // 共同异常传播。

    static Throwable collectFailure(Throwable failure, Throwable error) {
        if (failure == null) {
            return error;
        }
        if (failure != error) {
            failure.addSuppressed(error);
        }
        return failure;
    }

    static void throwFailure(Throwable failure) {
        if (failure instanceof RuntimeException) {
            throw (RuntimeException) failure;
        }
        if (failure instanceof Error) {
            throw (Error) failure;
        }
    }
}
