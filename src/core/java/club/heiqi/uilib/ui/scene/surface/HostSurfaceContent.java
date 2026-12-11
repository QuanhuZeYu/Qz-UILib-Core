package club.heiqi.uilib.ui.scene.surface;

import java.util.Objects;
import java.util.UUID;

/** 不可变宿主内容引用；UUID 只定位当前 consumer 的注册，不持有 renderer 或资源 owner。 */
public final class HostSurfaceContent {
    public final UUID rendererId;
    public final long version;
    public final HostSurfacePayload payload;

    public HostSurfaceContent(UUID rendererId, long version, HostSurfacePayload payload) {
        if (version < 0) {
            throw new IllegalArgumentException("宿主内容版本不得为负");
        }
        this.rendererId = Objects.requireNonNull(rendererId, "宿主注册身份");
        this.version = version;
        this.payload = Objects.requireNonNull(payload, "宿主内容");
    }

    @Override public boolean equals(Object other) {
        if (!(other instanceof HostSurfaceContent)) {
            return false;
        }
        HostSurfaceContent content = (HostSurfaceContent) other;
        return rendererId.equals(content.rendererId) && version == content.version
                && payload.equals(content.payload);
    }

    @Override public int hashCode() {
        return Objects.hash(rendererId, version, payload);
    }
}
