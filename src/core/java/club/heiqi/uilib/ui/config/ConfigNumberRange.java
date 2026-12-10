package club.heiqi.uilib.ui.config;

import java.util.function.Predicate;

/** 可读取的数值约束；配置声明与编辑组合共用同一校验，不依赖 UI。 */
public final class ConfigNumberRange implements Predicate<Double> {
    private final double minimum;
    private final double maximum;
    private final boolean integer;

    public ConfigNumberRange(double minimum, double maximum, boolean integer) {
        if (!Double.isFinite(minimum) || !Double.isFinite(maximum) || minimum > maximum) {
            throw new IllegalArgumentException("数值范围必须具有有限且有序的上下限");
        }
        this.minimum = minimum;
        this.maximum = maximum;
        this.integer = integer;
    }

    public double minimum() {
        return minimum;
    }

    public double maximum() {
        return maximum;
    }

    public boolean integer() {
        return integer;
    }

    @Override
    public boolean test(Double value) {
        return value != null && Double.isFinite(value)
                && value >= minimum && value <= maximum
                && (!integer || value == Math.rint(value));
    }
}
