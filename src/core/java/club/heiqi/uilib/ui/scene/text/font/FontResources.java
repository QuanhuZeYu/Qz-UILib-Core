package club.heiqi.uilib.ui.scene.text.font;

import club.heiqi.uilib.ui.scene.text.unicode.EmojiData;
import club.heiqi.uilib.ui.scene.text.unicode.UnicodeGraphemes;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Map;

/** 一次资源准备的不可变字节、元数据与候选事实。
 * prepare 由资源 owner 的 worker 调用，UI 只构造/重载 FontTextService 消费本对象。
 * 普通、具名数学、数学正文和工作区 UI 的完整候选在同一次准备中封口。
 */
public final class FontResources {
    public final long revision;
    public final UnicodeGraphemes.Profile unicodeProfile;
    public final List<FontSource> defaults;
    public final Map<String, List<FontSource>> named;
    public static final String MATH_PATH = "assets/qz_uilib/fonts/math/STIXTwoMath-Regular.otf";
    public static final String UI_PATH = "assets/qz_uilib/fonts/ui/NotoSansSC-VF.ttf";

    private FontResources(long revision, List<FontSource> defaults, Map<String, List<FontSource>> named,
            UnicodeGraphemes.Profile unicodeProfile) {
        this.revision = revision;
        this.unicodeProfile = Objects.requireNonNull(unicodeProfile, "unicodeProfile");
        this.defaults = prepared(defaults);
        Map<String, List<FontSource>> values = new LinkedHashMap<>();
        for (Map.Entry<String, List<FontSource>> entry : named.entrySet())
            values.put(entry.getKey(), prepared(entry.getValue()));
        this.named = Collections.unmodifiableMap(values);
    }

    /** 同步低级入口；UI owner 必须在资源 worker 上调用。builtins 和 defaults 共用来源对象。 */
    public static FontResources prepare(ClassLoader loader, long revision,
            List<FontSource> builtins, List<FontSource> defaults) {
        for (FontSource source : builtins) source.prepare();
        for (FontSource source : defaults) source.prepare();
        Map<String, List<FontSource>> mathText = MathTextFontSources.namedSources(loader, revision);
        for (List<FontSource> family : mathText.values()) {
            for (FontSource source : family) {
                source.prepare();
            }
        }
        try {
            UnicodeGraphemes.Profile unicode = new UnicodeGraphemes.Profile(EmojiData.bundled(loader));
            FontSource math = BundledFont.MATH.source(loader, revision).prepare();
            FontSource ui = BundledFont.UI.source(loader, revision).prepare();
            List<FontSource> uiChain = chain(Collections.singletonList(ui), builtins);
            return new FontResources(revision, defaults, named(mathText, defaults, math, uiChain), unicode);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /** 同步批处理入口；UI 宿主在资源 worker 中调用。 */
    public static FontResources prepare(ClassLoader loader, long revision, List<FontSource> defaults) {
        try {
            return prepare(loader, revision, BundledFont.sources(BundledFont.DEFAULTS, loader, revision), defaults);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    static Map<String, List<FontSource>> synchronousNamed(long revision, List<FontSource> defaults) {
        Map<String, List<FontSource>> mathText = MathTextFontSources.namedSources(revision);
        try {
            FontSource math = BundledFont.MATH.source(FontSource.class.getClassLoader(), revision);
            return named(mathText, defaults, math, UiFontSources.sans());
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    // 数学正文跟随用户候选，界面字体沿用内置尾链，路径只在界面链前加等宽字族。
    private static Map<String, List<FontSource>> named(Map<String, List<FontSource>> mathText,
            List<FontSource> defaults, FontSource math, List<FontSource> ui) {
        Map<String, List<FontSource>> result = new LinkedHashMap<>();
        for (Map.Entry<String, List<FontSource>> entry : mathText.entrySet()) {
            result.put(entry.getKey(), chain(entry.getValue(), defaults));
        }
        result.put("math", Collections.singletonList(math));
        result.put("uilib-ui", ui);
        result.put("settings-ui", ui);
        result.put("settings-path", chain(mathText.get(MathTextFontSources.MONO), ui));
        return result;
    }

    /** 同代候选变更复用已准备的具名头链与 UI 来源。 */
    public FontResources select(List<FontSource> candidates) {
        Map<String, List<FontSource>> selected = new LinkedHashMap<>(named);
        for (String name : MathTextFontSources.names()) {
            selected.put(name, chain(named.get(name).subList(0, 1), candidates));
        }
        return new FontResources(revision, candidates, selected, unicodeProfile);
    }

    public static List<FontSource> prepared(List<FontSource> sources) {
        List<FontSource> copy = new ArrayList<>(sources);
        for (FontSource source : copy)
            if (!source.isPrepared()) throw new IllegalStateException("字体资源尚未准备: " + source.id + " / " + source.origin);
        return Collections.unmodifiableList(copy);
    }

    private static List<FontSource> chain(List<FontSource> head, List<FontSource> tail) {
        List<FontSource> result = new ArrayList<>(head);
        result.addAll(tail);
        return Collections.unmodifiableList(result);
    }

    /** 纯路径目录；MC 可在主线程取得全部独立 stream，再交本代 worker 读、hash、close。 */
    public static List<String> resourcePaths() {
        List<String> result = new ArrayList<>();
        for (BundledFont font : BundledFont.DEFAULTS) {
            result.add(font.path);
        }
        MathTextFontSources.collectPaths(result);
        result.add(MATH_PATH);
        result.add(UI_PATH);
        for (String file : Arrays.asList("emoji-data.txt", "emoji-sequences.txt", "emoji-zwj-sequences.txt", "emoji-variation-sequences.txt"))
            result.add("assets/qz_uilib/unicode/emoji17/" + file);
        return Collections.unmodifiableList(result);
    }
}
