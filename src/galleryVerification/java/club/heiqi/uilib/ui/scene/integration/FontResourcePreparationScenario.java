package club.heiqi.uilib.ui.scene.integration;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import club.heiqi.uilib.testing.TestApplication;
import club.heiqi.uilib.ui.scene.text.TextLayout;
import club.heiqi.uilib.ui.scene.text.TextStyle;
import club.heiqi.uilib.ui.scene.text.font.FontFamilyResolver;
import club.heiqi.uilib.ui.scene.text.font.FontResources;
import club.heiqi.uilib.ui.scene.text.font.FontSource;
import club.heiqi.uilib.ui.scene.text.font.FontTextService;
import club.heiqi.uilib.ui.scene.text.font.MathTextFontSources;

/** 真实字体字节的 CPU 准备与代际合同；native/像素仍由 Platform 真实 FT/HB 场景取证。 */
public final class FontResourcePreparationScenario extends TestApplication {
    private static final String SANS_PATH = "assets/qz_uilib/fonts/math-text/sans/NotoSans-Regular.ttf";

    public static void main(String[] args) throws Exception {
        new FontResourcePreparationScenario().run();
    }

    @Override
    protected void runTests() throws Exception {
        scenario("逐路径预取后核验候选切换、同步布局与同路径换代", this::preparedGeneration);
        scenario("字族索引后文件改变不会混入同代family", this::familySnapshot);
    }

    private void preparedGeneration() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            FontResources first = worker.submit(() -> prepare(10, false)).get();
            FontResources selected = selectCustomFont(first);
            try (FontTextService fonts = new FontTextService(selected, new CoreFontEngineScenario.ContractEngine(), 4, 8, 128);
                    FontTextService sync = new FontTextService(selected.defaults, new CoreFontEngineScenario.ContractEngine())) {
                for (String name : Arrays.asList("default", "math", MathTextFontSources.ROMAN, MathTextFontSources.SANS,
                        MathTextFontSources.MONO, "uilib-ui", "settings-ui", "settings-path")) {
                    FontSource prepared = source(layout(fonts, name));
                    FontSource direct = source(layout(sync, name));
                    require(prepared.revision == first.revision && prepared.id.equals(direct.id)
                                    && prepared.contentFingerprint().equals(direct.contentFingerprint()),
                            name + " 预取与同步布局来源不一致: " + prepared + " / " + direct);
                }
                fonts.mathFont(new TextStyle("default", 16, -1));
                TextLayout old = layout(fonts, "uilib-ui");
                String before = source(old).contentFingerprint();
                FontResources next = worker.submit(() -> prepare(11, true)).get();
                fonts.reload(next);
                TextLayout changed = layout(fonts, "uilib-ui");
                require(changed.generation > old.generation, "重载未使布局失效");
                require(source(old).revision == first.revision && before.equals(source(old).contentFingerprint()),
                        "旧布局混入新代来源");
                String replacement = source(layout(fonts, MathTextFontSources.SANS)).contentFingerprint();
                require(source(changed).revision == next.revision && !before.equals(replacement)
                                && replacement.equals(source(changed).contentFingerprint()),
                        "同路径换字节后界面布局未使用新代字体");
                require(source(layout(fonts, "default")).equals(next.defaults.get(0)), "重载后仍使用旧代用户候选");
            }
        } finally {
            worker.shutdown();
        }
    }

    private static FontResources selectCustomFont(FontResources first) {
        // 用独立于内置尾链的真实来源模拟用户只保留一个候选。
        List<FontSource> custom = first.named.get(MathTextFontSources.SANS).subList(0, 1);
        FontResources selected = first.select(custom);
        for (String name : Arrays.asList(MathTextFontSources.ROMAN, MathTextFontSources.SANS, MathTextFontSources.MONO)) {
            List<FontSource> original = first.named.get(name);
            List<FontSource> changed = selected.named.get(name);
            require(original.subList(1, original.size()).equals(first.defaults), name + " 修改了原快照的默认尾链");
            require(changed.get(0).equals(original.get(0)) && changed.subList(1, changed.size()).equals(custom),
                    name + " 未保留正文字族或未切换用户尾链");
        }
        List<FontSource> ui = selected.named.get("uilib-ui");
        require(ui.subList(1, ui.size()).equals(first.defaults) && ui.equals(selected.named.get("settings-ui")),
                "用户候选覆盖了界面内置尾链");
        List<FontSource> path = selected.named.get("settings-path");
        require(path.get(0).equals(selected.named.get(MathTextFontSources.MONO).get(0))
                        && path.subList(1, path.size()).equals(ui),
                "路径字体应在界面候选前优先使用等宽字族");
        require(selected.defaults.equals(custom), "同代切换未采用用户候选");
        return selected;
    }

    private static TextLayout layout(FontTextService fonts, String name) {
        return fonts.layout("A", new TextStyle(name, 16, -1), 500);
    }

    private static FontSource source(TextLayout layout) {
        return layout.lines().get(0).glyphs().get(0).source;
    }

    private static FontResources prepare(long revision, boolean replaceUi) throws IOException {
        Thread worker = Thread.currentThread();
        List<String> paths = FontResources.resourcePaths();
        Set<String> pending = new HashSet<>(paths);
        Set<String> open = new HashSet<>();
        require(pending.size() == paths.size(), "预取目录包含重复路径");
        ClassLoader loader = new ClassLoader(FontResourcePreparationScenario.class.getClassLoader()) {
            @Override
            public InputStream getResourceAsStream(String path) {
                require(Thread.currentThread() == worker, "非准备线程开流: " + path);
                require(pending.remove(path), "目录外或重复开流: " + path);
                String actual = replaceUi && FontResources.UI_PATH.equals(path) ? SANS_PATH : path;
                InputStream stream = super.getResourceAsStream(actual);
                require(stream != null, "随包资源缺失: " + actual);
                open.add(path);
                return new FilterInputStream(stream) {
                    @Override
                    public int read() throws IOException {
                        require(Thread.currentThread() == worker, "非准备线程读流: " + path);
                        return in.read();
                    }

                    @Override
                    public int read(byte[] bytes, int offset, int length) throws IOException {
                        require(Thread.currentThread() == worker, "非准备线程读流: " + path);
                        return in.read(bytes, offset, length);
                    }

                    @Override
                    public void close() throws IOException {
                        require(Thread.currentThread() == worker, "非准备线程关流: " + path);
                        in.close();
                        open.remove(path);
                    }
                };
            }
        };
        List<FontSource> builtins = FontTextService.defaultSources(loader, revision);
        FontResources resources = FontResources.prepare(loader, revision, builtins, builtins);
        require(pending.isEmpty(), "预取遗漏: " + pending);
        require(open.isEmpty(), "预取未关闭: " + open);
        return resources;
    }

    private void familySnapshot() throws Exception {
        ClassLoader loader = getClass().getClassLoader();
        Path directory = Files.createTempDirectory("uilib-font-snapshot-");
        Path file = directory.resolve("selected.ttf");
        try {
            try (InputStream source = loader.getResourceAsStream(SANS_PATH)) {
                Files.copy(source, file);
            }
            FontFamilyResolver resolver = new FontFamilyResolver(Collections.singletonList(file), Collections.emptyList(), 20, System.err::println);
            FontSource original = resolver.family(file, "selected");
            String fingerprint = original.contentFingerprint();
            try (InputStream source = loader.getResourceAsStream("assets/qz_uilib/fonts/math-text/mono/IBMPlexMono-Regular.ttf")) {
                Files.copy(source, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            FontSource sameGeneration = resolver.family(file, "selected-again");
            require(fingerprint.equals(sameGeneration.contentFingerprint()), "family重新开文件导致代际串内容");
            FontFamilyResolver next = new FontFamilyResolver(Collections.singletonList(file), Collections.emptyList(), 21, System.err::println);
            require(!fingerprint.equals(next.family(file, "next").contentFingerprint()), "新代没有观察真实字体文件变化");
            System.out.println("FONT_FAMILY_SNAPSHOT sameGenerationStable=true nextGenerationChanged=true");
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(directory);
        }
    }
}
