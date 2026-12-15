package club.heiqi.uilib.ui.media.spi;

import club.heiqi.uilib.ui.media.MediaAudioOutput;

/** 音频 owner 线程专用输出，设备、context 与增益限本播放流。 */
public interface MediaAudioSink extends AutoCloseable {
    boolean queue(MediaPcm pcm) throws Exception;

    /** 输入结束后提交处理器尾帧。返回 false 表示设备背压，消费后继续，不能提前结算 EOF。 */
    default boolean finish() throws Exception {
        return true;
    }

    default MediaAudioOutput output() {
        return MediaAudioOutput.UNKNOWN;
    }

    void playing(boolean playing) throws Exception;
    void gain(double zeroToOne) throws Exception;
    void reset(long generation, long positionNanos) throws Exception;
    MediaAudioPosition position() throws Exception;
    String deviceDescription();
    @Override void close() throws Exception;
}
