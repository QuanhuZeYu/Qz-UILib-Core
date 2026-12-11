package club.heiqi.uilib.ui.scene.surface;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 宿主内容的小型纯值快照；只保存字符串、布尔、有限数值及其 Map/List 组合。
 * 网格和宿主资源归注册 renderer，载荷只引用业务版本与当前参数。 */
public final class HostSurfacePayload {
    private final Map<String, Object> values;

    private HostSurfacePayload(Map<String, Object> values) {
        this.values = values;
    }

    public static HostSurfacePayload of(Map<String, ?> values) {
        return new HostSurfacePayload(copyMap(Objects.requireNonNull(values, "宿主内容"),
                new IdentityHashMap<>(), 0));
    }

    /** 返回递归不可变的值树；没有业务对象、状态来源或执行闭包。 */
    public Map<String, Object> values() {
        return values;
    }

    private static Map<String, Object> copyMap(Map<?, ?> source,
            IdentityHashMap<Object, Boolean> visiting, int depth) {
        enter(source, visiting, depth);
        try {
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : source.entrySet()) {
                if (!(entry.getKey() instanceof String)) {
                    throw new IllegalArgumentException("宿主内容键必须为字符串");
                }
                result.put((String) entry.getKey(), copy(entry.getValue(), visiting, depth + 1));
            }
            return Collections.unmodifiableMap(result);
        } finally {
            visiting.remove(source);
        }
    }

    private static Object copy(Object value, IdentityHashMap<Object, Boolean> visiting, int depth) {
        if (value == null || value instanceof String || value instanceof Boolean
                || value instanceof Byte || value instanceof Short || value instanceof Integer
                || value instanceof Long) {
            return value;
        }
        if (value instanceof Float && Float.isFinite((Float) value)
                || value instanceof Double && Double.isFinite((Double) value)) {
            return value;
        }
        if (value instanceof Map) {
            return copyMap((Map<?, ?>) value, visiting, depth);
        }
        if (value instanceof List) {
            enter(value, visiting, depth);
            try {
                List<Object> result = new ArrayList<>();
                for (Object element : (List<?>) value) {
                    result.add(copy(element, visiting, depth + 1));
                }
                return Collections.unmodifiableList(result);
            } finally {
                visiting.remove(value);
            }
        }
        throw new IllegalArgumentException("宿主内容只接受纯值: " + value.getClass().getName());
    }

    private static void enter(Object value, IdentityHashMap<Object, Boolean> visiting, int depth) {
        if (depth > 64 || visiting.put(value, Boolean.TRUE) != null) {
            throw new IllegalArgumentException("宿主内容包含循环或嵌套过深");
        }
    }

    @Override public boolean equals(Object other) {
        return other instanceof HostSurfacePayload && values.equals(((HostSurfacePayload) other).values);
    }

    @Override public int hashCode() {
        return values.hashCode();
    }
}
