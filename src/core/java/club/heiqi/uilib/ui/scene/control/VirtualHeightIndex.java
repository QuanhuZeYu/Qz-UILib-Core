package club.heiqi.uilib.ui.scene.control;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 从稳定键与纯高度事实维护前缀索引。 */
final class VirtualHeightIndex<K> {
    private List<K> keys = Collections.emptyList();
    private final Map<K, Integer> positions = new HashMap<>();
    private final Map<K, Integer> measured = new HashMap<>();
    private final Set<K> stale = new HashSet<>();
    private final Set<K> omitted = new HashSet<>();
    private long[] sums = new long[1];
    private int estimate = 1, gap;
    private int columns = 1;

    void reconcile(List<K> order, int estimatedHeight, int spacing, boolean invalidate) {
        reconcile(order, estimatedHeight, spacing, invalidate, 1);
    }

    void reconcile(List<K> order, int estimatedHeight, int spacing, boolean invalidate, int nextColumns) {
        if (estimatedHeight <= 0 || spacing < 0)
            throw new IllegalArgumentException("集合估算行高须为正，间距不能为负");
        List<K> next = new ArrayList<>(order);
        Set<K> unique = new HashSet<>();
        for (K key : next)
            if (!unique.add(Objects.requireNonNull(key, "集合键")))
                throw new IllegalArgumentException("集合业务键重复: " + key);
        if (invalidate || estimate != estimatedHeight || columns != nextColumns) {
            measured.clear();
            stale.clear();
            omitted.clear();
        } else {
            // 末尾追加只影响未满的末行，整行移动也可继续使用原度量。
            if (columns > 1) {
                unique.clear();
                for (int start = 0; start < next.size();) {
                    int count = Math.min(columns, next.size() - start);
                    if (sameRow(next, start, count)) unique.add(next.get(start));
                    start += count;
                }
            }
            measured.keySet().retainAll(unique);
            stale.retainAll(unique);
            omitted.retainAll(unique);
        }
        columns = nextColumns;
        estimate = estimatedHeight;
        gap = spacing;
        keys = Collections.unmodifiableList(next);
        positions.clear();
        sums = new long[rowCount() + 1];
        for (int i = 0; i < keys.size(); i++) {
            positions.put(keys.get(i), i);
            if (i % columns == 0) add(i, weight(i));
        }
    }

    private boolean sameRow(List<K> next, int start, int count) {
        int old = position(next.get(start));
        if (old < 0 || first(old) != old || after(old) - old != count) return false;
        for (int i = 1; i < count; i++) {
            if (!keys.get(old + i).equals(next.get(start + i))) return false;
        }
        return true;
    }

    int rowCount() {
        return keys.isEmpty() ? 0 : (keys.size() - 1) / columns + 1;
    }

    int first(int index) {
        return index - index % columns;
    }

    int after(int index) {
        int start = first(index);
        return start + Math.min(columns, size() - start);
    }

    /** 直接跨过已经确认不贡献高度的整段，不让首尾可见项钉住中间的隐藏视图。 */
    int nextVisible(int index) {
        int next = index + 1;
        if (next >= size() || next % columns != 0 || weight(next) != 0) return next;
        return at(start(next));
    }

    private K rowKey(K key) {
        if (columns == 1) return key;
        int index = position(key);
        return index < 0 ? key : keys.get(first(index));
    }

    int size() { return keys.size(); }
    K key(int index) { return keys.get(index); }
    int position(K key) { Integer value = positions.get(key); return value == null ? -1 : value; }
    int height(int index) {
        K key = keys.get(first(index));
        if (omitted.contains(key)) return 0;
        Integer value = measured.get(key);
        return value == null ? estimate : value;
    }
    private long weight(int index) { return omitted.contains(keys.get(index)) ? 0 : (long)height(index) + gap; }
    boolean known(K key) {
        K row = rowKey(key);
        return !stale.contains(row) && (measured.containsKey(row) || omitted.contains(row));
    }

    boolean measure(K key, int height) {
        key = rowKey(key);
        if (height < 0) throw new IllegalArgumentException("集合行高不能为负: " + key);
        int index = position(key);
        if (index < 0) return false;
        long previous = weight(index);
        stale.remove(key); omitted.remove(key); measured.put(key, height);
        long next = (long)height + gap;
        if (previous == next) return false;
        add(index, next - previous);
        return true;
    }

    boolean omit(K key) {
        key = rowKey(key);
        int index = position(key);
        if (index < 0 || omitted.contains(key)) return false;
        long previous = weight(index); stale.remove(key); omitted.add(key); measured.remove(key); add(index, -previous);
        return previous != 0;
    }

    /** 同键新内容结束精确资格，旧正高度只作重测前的估算，避免整段前缀退回统一初值。 */
    void stale(K key) {
        key = rowKey(key);
        Integer previous = measured.get(key);
        if (previous != null && previous > 0) stale.add(key);
        else invalidate(key); // 零高与省略须重新提供准备区段，才能观察恢复后的当前内容。
    }

    void invalidate(K key) {
        key = rowKey(key);
        int index = position(key);
        if (index < 0) return;
        long previous = weight(index);
        stale.remove(key);
        boolean changed = omitted.remove(key) | (measured.remove(key) != null);
        if (changed) add(index, (long)estimate + gap - previous);
    }

    long start(int index) {
        long value = 0;
        int row = index >= size() ? rowCount() : index / columns;
        for (int i = row; i > 0; i -= i & -i)
            value += sums[i];
        return value;
    }

    long total() { return keys.isEmpty() ? 0 : Math.max(0, start(keys.size()) - gap); }

    int extent() {
        long total = total();
        if (total > Integer.MAX_VALUE) throw new IllegalArgumentException("集合内容高度超出scene像素范围: " + total);
        return (int) total;
    }

    /** 返回覆盖该内容位置的行；间距属于前一行的区段，末尾之后返回size。 */
    int at(long pixel) {
        if (keys.isEmpty() || pixel >= total()) return keys.size();
        long target = Math.max(0, pixel);
        int position = 0;
        for (int step = Integer.highestOneBit(rowCount()); step != 0; step >>= 1) {
            int next = position + step;
            if (next < sums.length && sums[next] <= target) {
                position = next;
                target -= sums[next];
            }
        }
        return position * columns;
    }

    private void add(int index, long delta) {
        for (int i = index / columns + 1; i < sums.length; i += i & -i) sums[i] += delta;
    }

    void clear() {
        keys = Collections.emptyList(); positions.clear(); measured.clear(); stale.clear(); omitted.clear(); sums = new long[1];
    }
}
