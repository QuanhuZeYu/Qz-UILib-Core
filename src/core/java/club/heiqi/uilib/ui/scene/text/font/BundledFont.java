package club.heiqi.uilib.ui.scene.text.font;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 随包字体只登记来源，不持有加载器、字体字节或解析结果。候选顺序也是配置的默认顺序。 */
final class BundledFont {
    private static final String BASE = "assets/qz_uilib/fonts/";
    static final List<BundledFont> DEFAULTS = Collections.unmodifiableList(Arrays.asList(
            new BundledFont("unifont", BASE + "unifont/unifont-16.0.04.otf", false),
            new BundledFont("noto-arabic", BASE + "noto/NotoSansArabic.ttf", false, "Arab"),
            new BundledFont("noto-devanagari", BASE + "noto/NotoSansDevanagari.ttf", false, "Deva"),
            new BundledFont("noto-thai", BASE + "noto/NotoSansThai.ttf", false, "Thai"),
            new BundledFont("noto-color-emoji", BASE + "noto/NotoColorEmoji.ttf", true),
            new BundledFont("noto-emoji-text", BASE + "noto/NotoEmoji.ttf", false),
            new BundledFont("noto-bengali", BASE + "noto/NotoSansBengali.ttf", false, "Beng"),
            new BundledFont("noto-gurmukhi", BASE + "noto/NotoSansGurmukhi.ttf", false, "Guru"),
            new BundledFont("noto-gujarati", BASE + "noto/NotoSansGujarati.ttf", false, "Gujr"),
            new BundledFont("noto-oriya", BASE + "noto/NotoSansOriya.ttf", false, "Orya"),
            new BundledFont("noto-tamil", BASE + "noto/NotoSansTamil.ttf", false, "Taml"),
            new BundledFont("noto-telugu", BASE + "noto/NotoSansTelugu.ttf", false, "Telu"),
            new BundledFont("noto-kannada", BASE + "noto/NotoSansKannada.ttf", false, "Knda"),
            new BundledFont("noto-malayalam", BASE + "noto/NotoSansMalayalam.ttf", false, "Mlym"),
            new BundledFont("noto-sinhala", BASE + "noto/NotoSansSinhala.ttf", false, "Sinh"),
            new BundledFont("noto-symbols", BASE + "noto/NotoSansSymbols-Regular.ttf", false)));
    static final BundledFont MATH = new BundledFont("stix-two-math", FontResources.MATH_PATH, false);
    static final BundledFont UI = new BundledFont("uilib-settings-ui", FontResources.UI_PATH, false);

    final String path;
    private final String id;
    private final boolean color;
    private final Set<String> scripts;

    BundledFont(String id, String path, boolean color, String... scripts) {
        this.id = id;
        this.path = path;
        this.color = color;
        this.scripts = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(scripts)));
    }

    FontSource source(ClassLoader loader, long revision) throws IOException {
        return FontSource.resource(id, revision, loader, path, color, scripts);
    }

    static List<FontSource> sources(List<BundledFont> fonts, ClassLoader loader, long revision) throws IOException {
        List<FontSource> sources = new ArrayList<>(fonts.size());
        for (BundledFont font : fonts) {
            sources.add(font.source(loader, revision));
        }
        return Collections.unmodifiableList(sources);
    }
}
