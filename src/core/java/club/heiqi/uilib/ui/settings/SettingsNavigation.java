package club.heiqi.uilib.ui.settings;

import club.heiqi.uilib.ui.reactive.ReactiveDomain;
import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.reactive.Signal;
import club.heiqi.uilib.ui.scene.control.SceneScrollViewport;
import club.heiqi.uilib.ui.scene.host.ScenePageContext;
import club.heiqi.uilib.ui.scene.input.SceneFocusTraversal;
import club.heiqi.uilib.ui.scene.layout.SceneGeometryView;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.runtime.BindingActivation;
import club.heiqi.uilib.ui.scene.runtime.MountHandle;
import club.heiqi.uilib.ui.scene.runtime.NodeBinding;
import club.heiqi.uilib.ui.scene.runtime.SceneFocusRouter;
import club.heiqi.uilib.ui.scene.runtime.SceneRuntime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 设置分类与稳定字段目标；焦点和必要显露沿正式 Scene 路由结算。 */
public final class SettingsNavigation {
    private final ReactiveDomain domain;
    private final Signal<String> selected;
    private final ReadableSignal<String> selectedView;
    private final Map<String, Map<String, SceneNode>> fields = new HashMap<>();
    private Set<String> sections;
    private Session session;

    public SettingsNavigation(ReactiveDomain domain) {
        this.domain = Objects.requireNonNull(domain, "domain");
        domain.checkWrite();
        selected = domain.signal("");
        selectedView = selected::get;
    }

    public ReadableSignal<String> selected() {
        domain.checkAccess();
        return selectedView;
    }

    /** 分类由模板声明；初始化前可指定初始分类，初始化后未知分类返回 false。 */
    public boolean select(String section) {
        domain.checkWrite();
        Objects.requireNonNull(section, "section");
        if (sections != null && !sections.contains(section)) {
            return false;
        }
        if (session != null) {
            session.cancel();
            session.viewport.moveToPixels(0);
        }
        selected.set(section);
        return true;
    }

    /** 登记编辑节点或字段容器，返回原节点；销毁时释放登记，同名活跃目标须唯一。 */
    public SceneNode register(String section, String field, SceneNode target) {
        domain.checkWrite();
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(target, "target");
        if (target.destroyed() || target.retired()) {
            throw new IllegalArgumentException("设置字段目标已结束：" + section + "/" + field);
        }
        if (sections != null && !sections.contains(section)) {
            throw new IllegalArgumentException("未知设置分类：" + section);
        }
        Map<String, SceneNode> registered = fields.computeIfAbsent(section, key -> new HashMap<>());
        SceneNode previous = registered.get(field);
        if (previous == target) {
            return target;
        }
        if (previous != null) {
            throw new IllegalArgumentException("重复设置字段：" + section + "/" + field);
        }
        registered.put(field, target);
        target.own(() -> {
            registered.remove(field, target);
            if (registered.isEmpty()) {
                fields.remove(section, registered);
            }
            if (session != null && session.pending != null && session.pending.mount.node() == target) {
                session.cancel();
            }
        });
        return target;
    }

    /** 接纳一次定位意图；未知、未挂载或已关闭的目标返回 false，不保留迟到请求。 */
    public boolean reveal(String section, String field) {
        domain.checkWrite();
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(field, "field");
        Map<String, SceneNode> registered = fields.get(section);
        SceneNode target = registered == null ? null : registered.get(field);
        Session current = session;
        if (current == null || target == null || target.runtime() != current.runtime
                || !current.mount.active() || !contains(current.panels.get(section), target)) {
            return false;
        }
        current.cancel();
        SceneFocusRouter.IntentHandle intent = current.runtime.interactive(current.mount.node())
                ? current.runtime.focusRouter().beginIntent() : null;
        current.pending = new Request(section, current.runtime.captureMount(target), intent);
        if (intent != null) {
            selected.set(section);
        }
        // 同分类的重复定位也进入正式几何批次；不在旧显隐声明上提前聚焦。
        current.runtime.invalidateGeometry(current.mount.node());
        return true;
    }

    void initialize(ScenePageContext context, List<String> ids) {
        domain.checkWrite();
        if (context.domain() != domain) {
            throw new IllegalArgumentException("设置导航与页面必须使用同一状态域");
        }
        if (session != null) {
            throw new IllegalStateException("设置导航已连接其他页面");
        }
        Set<String> available = new HashSet<>(ids);
        String initial = selected.get();
        if (initial.isEmpty()) {
            selected.set(ids.isEmpty() ? "" : ids.get(0));
        } else if (!available.contains(initial)) {
            throw new IllegalArgumentException("未知初始设置分类：" + initial);
        }
        for (String section : fields.keySet()) {
            if (!available.contains(section)) {
                throw new IllegalArgumentException("未知设置字段分类：" + section);
            }
        }
        sections = available;
    }

    NodeBinding bind(SceneScrollViewport viewport, Map<String, SceneNode> panels) {
        return (runtime, node, owner) -> {
            if (session != null) {
                throw new IllegalStateException("设置导航已连接其他页面");
            }
            Session mounted = new Session(runtime, runtime.captureMount(node), viewport, panels);
            session = mounted;
            owner.own(mounted::close);
            owner.own(runtime.observeGeometry(node, mounted::settle));
            return new BindingActivation() {
                @Override public void refresh() {}
                @Override public void close() {
                    mounted.close();
                }
            };
        };
    }

    private static boolean contains(SceneNode root, SceneNode target) {
        if (root == null) {
            return false;
        }
        for (SceneNode node = target; node != null; node = node.parent()) {
            if (node == root) {
                return true;
            }
        }
        return false;
    }

    private final class Session {
        final SceneRuntime runtime;
        final MountHandle mount;
        final SceneScrollViewport viewport;
        final Map<String, SceneNode> panels;
        Request pending;

        Session(SceneRuntime runtime, MountHandle mount, SceneScrollViewport viewport, Map<String, SceneNode> panels) {
            this.runtime = runtime;
            this.mount = mount;
            this.viewport = viewport;
            this.panels = panels;
        }

        void settle(SceneGeometryView geometry) {
            Request request = pending;
            if (request == null || session != this) {
                return;
            }
            SceneNode target = request.mount.node();
            if (geometry == null || !mount.active() || !request.mount.active()
                    || !runtime.interactive(mount.node()) || !contains(panels.get(request.section), target)) {
                cancel();
                return;
            }
            if (request.intent == null) {
                // Select 确认先发布关闭信号，正式几何返回页面范围后才能取得定位许可。
                // 活跃模态已在上面拒绝，不能靠提前切分类隐藏其来源来穿透输入范围。
                // SceneFramePipeline 在下一输入路由前结算几何，此阶段不跨用户输入等待。
                request.intent = runtime.focusRouter().beginIntent();
                if (!selected.get().equals(request.section)) {
                    selected.set(request.section);
                    runtime.invalidateGeometry(mount.node());
                    return;
                }
            }
            if (!request.intent.getAsBoolean() || !selected.get().equals(request.section)
                    || !runtime.interactive(target) || geometry.get(target) == null) {
                cancel();
                return;
            }
            if (request.cursor == null) {
                request.cursor = runtime.beginFocusTraversal(target, null, false);
            }
            SceneFocusTraversal.Result result = request.cursor.prepare();
            if (pending != request || !request.intent.getAsBoolean()) {
                if (pending == request) {
                    cancel();
                }
                return;
            }
            if (result.status == SceneFocusTraversal.Result.Status.WAITING) {
                return;
            }
            cancel();
            if (result.status == SceneFocusTraversal.Result.Status.READY) {
                request.intent.navigateTo(runtime.captureMount(result.target));
            } else if (result.status == SceneFocusTraversal.Result.Status.END && request.intent.getAsBoolean()) {
                // 只读说明等字段没有编辑目标时，显露字段本身并保留当前焦点。
                runtime.requestInputReveal(target);
            }
        }

        void cancel() {
            Request previous = pending;
            pending = null;
            if (previous != null && previous.cursor != null) {
                previous.cursor.close();
            }
        }

        void close() {
            cancel();
            if (session == this) {
                session = null;
            }
        }
    }

    private static final class Request {
        final String section;
        final MountHandle mount;
        SceneFocusRouter.IntentHandle intent;
        SceneFocusTraversal.Cursor cursor;

        Request(String section, MountHandle mount, SceneFocusRouter.IntentHandle intent) {
            this.section = section;
            this.mount = mount;
            this.intent = intent;
        }
    }
}
