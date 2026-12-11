package club.heiqi.uilib.ui.scene.geometry;

import java.util.Objects;

/** 不可变的逐顶点非预乘 RGBA；RGB 保留 sRGB 编码通道，alpha 独立插值。 */
public final class SceneVertexColors {
    private final float[] rgba;

    private SceneVertexColors(float[] rgba) {
        this.rgba = rgba;
    }

    /** 将 0xAARRGGBB 快照为归一化通道，不保留调用方数组。 */
    public static SceneVertexColors fromArgb(int[] colors) {
        Objects.requireNonNull(colors, "顶点颜色");
        float[] rgba = new float[Math.multiplyExact(colors.length, 4)];
        for (int vertex = 0; vertex < colors.length; vertex++) {
            int color = colors[vertex];
            int offset = vertex * 4;
            rgba[offset] = (color >>> 16 & 255) / 255f;
            rgba[offset + 1] = (color >>> 8 & 255) / 255f;
            rgba[offset + 2] = (color & 255) / 255f;
            rgba[offset + 3] = (color >>> 24) / 255f;
        }
        return new SceneVertexColors(rgba);
    }

    /** 裁剪后的通道继续保留浮点精度，不重新量化为八位颜色。 */
    public static SceneVertexColors fromRgba(float[] channels) {
        Objects.requireNonNull(channels, "顶点颜色通道");
        if (channels.length % 4 != 0) throw new IllegalArgumentException("顶点颜色通道数量须为4的倍数");
        float[] rgba = channels.clone();
        for (float value : rgba) {
            if (!Float.isFinite(value) || value < 0 || value > 1) {
                throw new IllegalArgumentException("顶点颜色通道须在0到1之间");
            }
        }
        return new SceneVertexColors(rgba);
    }

    public int vertexCount() {
        return rgba.length / 4;
    }

    /** channel 按 0=R、1=G、2=B、3=A 读取，返回未预乘通道。 */
    public float channel(int vertex, int channel) {
        if (vertex < 0 || vertex >= vertexCount() || channel < 0 || channel >= 4) {
            throw new IndexOutOfBoundsException("顶点颜色索引越界");
        }
        return rgba[vertex * 4 + channel];
    }

    /** 用原顶点顺序生成提交载荷；重复末顶点可沿原固定 EBO 表示单个三角形。 */
    public SceneVertexColors select(int... vertices) {
        Objects.requireNonNull(vertices, "顶点索引");
        float[] selected = new float[Math.multiplyExact(vertices.length, 4)];
        for (int i = 0; i < vertices.length; i++) {
            int vertex = vertices[i];
            if (vertex < 0 || vertex >= vertexCount()) {
                throw new IndexOutOfBoundsException("顶点颜色索引越界");
            }
            System.arraycopy(rgba, vertex * 4, selected, i * 4, 4);
        }
        return new SceneVertexColors(selected);
    }

    /** 呈现透明度仅乘 alpha，RGB 及三角形内部颜色插值保持原值。 */
    public SceneVertexColors withOpacity(float opacity) {
        if (!Float.isFinite(opacity) || opacity < 0 || opacity > 1) {
            throw new IllegalArgumentException("顶点透明度须在0到1之间");
        }
        if (opacity == 1) return this;
        float[] faded = rgba.clone();
        for (int i = 3; i < faded.length; i += 4) faded[i] *= opacity;
        return new SceneVertexColors(faded);
    }
}
