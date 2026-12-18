package club.heiqi.uilib.ui.scene.control;

import club.heiqi.uilib.ui.scene.text.TextStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 纯解析控件占位度量，配色、动效与圆角由绘制声明维护。 */
public final class SceneControlMetrics {
    public enum Kind { LABEL, BUTTON, MODERN_BUTTON, FIELD, SYMBOL, SLIDER, SCROLLBAR, TOOLTIP,
        TABS, POPUP, TREE, TABLE, VIRTUAL, CARD, PANEL }
    public final TextStyle textStyle;
    public final int padding, gap, radius, iconSize, iconGap;
    public final int sliderWidth, sliderHeight, sliderInset, sliderThickness, sliderThumbRadius;
    public final int scrollbarThickness, scrollbarMinimumThumb, scrollbarInset;
    public final int treeIndent, treeMarkerSlot, rowHeightEstimate, popupWidth;
    private final Kind kind;
    SceneControlMetrics(SceneTheme theme, Kind kind, TextStyle style) {
        this.kind = kind; textStyle = style;
        float em = style.logicalEm;
        padding = kind == Kind.LABEL ? 0 : kind == Kind.SYMBOL ? theme.symbolPadding()
                : kind == Kind.TOOLTIP ? Math.max(theme.spacing(4), Math.round(em * .4f)) : theme.padding;
        gap = kind == Kind.TOOLTIP ? Math.max(theme.spacing(2), padding / 2) : theme.gap;
        iconGap = gap;
        iconSize = Math.max(1, Math.round(kind == Kind.SYMBOL ? em * 1.125f : em));
        radius = radius(theme, kind, em, padding);
        sliderWidth = Math.round(em * 10);
        sliderHeight = Math.max(theme.spacing(28), Math.round(em * 2));
        sliderThickness = Math.max(theme.spacing(3), Math.round(em * .25f));
        sliderThumbRadius = Math.max(theme.spacing(5), Math.round(em * .5f));
        sliderInset = sliderThumbRadius;
        scrollbarThickness = Math.max(1, theme.spacing(11));
        scrollbarMinimumThumb = Math.max(1, theme.spacing(25));
        scrollbarInset = theme.spacing(2);
        treeIndent = Math.max(1, Math.round(em));
        treeMarkerSlot = Math.max(1, Math.round(em * 2));
        rowHeightEstimate = kind == Kind.POPUP ? Math.max(1, Math.round(em * 1.5f) + padding * 2)
                : Math.max(1, Math.round(em * 2.5f));
        popupWidth = Math.max(1, Math.round(em * 18));
    }
    private static int radius(SceneTheme theme, Kind kind, float em, int padding) {
        // 工作台的间距可以压缩，轮廓则跟随有效字号，紧凑窗口保留同样的层级。
        switch (kind) {
            case PANEL:
                return theme.workbench ? Math.round(em) : theme.spacing(12);
            case CARD:
                return theme.workbench ? Math.round(em * .75f) : theme.spacing(12);
            case MODERN_BUTTON:
            case FIELD:
            case TOOLTIP:
                return theme.workbench ? Math.round(em * .5f) : theme.spacing(8);
            case POPUP:
                return Math.max(1, padding);
            case SCROLLBAR:
                return theme.spacing(3);
            default:
                return 0;
        }
    }

    public Object layoutKey() {
        List<Object> values = new ArrayList<>(Arrays.asList(kind, textStyle.layoutStyle(), padding, gap));
        switch (kind) {
            case BUTTON: case MODERN_BUTTON: case SYMBOL: case TABS: case POPUP:
                values.add(iconSize); values.add(iconGap); break;
            case SLIDER: values.addAll(Arrays.asList(sliderWidth, sliderHeight, sliderInset, sliderThickness, sliderThumbRadius)); break;
            case SCROLLBAR: values.addAll(Arrays.asList(scrollbarThickness, scrollbarMinimumThumb, scrollbarInset)); break;
            default: break;
        }
        if (kind == Kind.TREE) values.addAll(Arrays.asList(treeIndent, treeMarkerSlot));
        if (kind == Kind.POPUP) values.add(popupWidth);
        return Collections.unmodifiableList(values);
    }
}
