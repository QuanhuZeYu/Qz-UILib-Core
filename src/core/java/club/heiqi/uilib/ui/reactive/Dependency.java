package club.heiqi.uilib.ui.reactive;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 内部依赖边；先完整传播失效，观察通知由状态域在失效边界结束后统一同步调用。 */
abstract class Dependency {
    final ReactiveDomain domain;
    // 单个订阅无需哈希表；共享来源按首次读取顺序通知。
    private Set<Tracker> dependents = Collections.emptySet();

    Dependency(ReactiveDomain domain) {
        this.domain = domain;
    }

    final void track() {
        domain.checkAccess();
        Tracker tracker = domain.tracker;
        if (tracker == null || tracker.disposed) return;
        if (dependents.isEmpty()) {
            dependents = Collections.singleton(tracker);
        } else {
            if (dependents.size() == 1) {
                if (dependents.contains(tracker)) return;
                dependents = new LinkedHashSet<>(dependents);
            }
            if (!dependents.add(tracker)) return;
        }
        tracker.sources.add(this);
    }

    final void remove(Tracker tracker) {
        if (dependents.size() == 1) {
            if (dependents.contains(tracker)) dependents = Collections.emptySet();
        } else {
            dependents.remove(tracker);
        }
    }

    final void invalidateDependents() {
        domain.invalidate(() -> {
            if (dependents.size() == 1) {
                dependents.iterator().next().invalidate();
            } else if (!dependents.isEmpty()) {
                for (Tracker tracker : dependents.toArray(new Tracker[dependents.size()])) {
                    tracker.invalidate();
                }
            }
        });
    }
}

abstract class Tracker extends Dependency {
    // 依赖端已经去重，反向联系只需按收集顺序解除。
    final List<Dependency> sources = new ArrayList<>(0);
    boolean disposed;

    Tracker(ReactiveDomain domain) {
        super(domain);
    }

    final void detachSources() {
        for (int i = 0; i < sources.size(); i++) sources.get(i).remove(this);
        sources.clear();
    }

    final void checkAlive() {
        domain.checkAccess();
        if (disposed) throw new IllegalStateException("响应对象已释放");
    }

    abstract void invalidate();
}
