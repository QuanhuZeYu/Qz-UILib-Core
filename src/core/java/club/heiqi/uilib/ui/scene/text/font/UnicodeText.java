package club.heiqi.uilib.ui.scene.text.font;

import club.heiqi.uilib.ui.scene.text.InlineBox;
import club.heiqi.uilib.ui.scene.text.TextInput;
import club.heiqi.uilib.ui.scene.text.TextLayout.Diagnostic;
import club.heiqi.uilib.ui.scene.text.unicode.EmojiData;
import club.heiqi.uilib.ui.scene.text.unicode.UnicodeGraphemes;

import com.ibm.icu.lang.UCharacter;
import com.ibm.icu.lang.UProperty;
import com.ibm.icu.lang.UScript;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/** 可视化控制符并执行 Unicode 分段，所有范围映射回 TextInput。 */
final class UnicodeText {
    final TextInput input;
    final String display;
    final int[] logical;
    private final java.util.Map<Integer, InlineBox> boxes = new java.util.HashMap<>();
    final List<Diagnostic> diagnostics = new ArrayList<Diagnostic>();

    UnicodeText(TextInput input) {
        this(input, club.heiqi.uilib.ui.scene.text.TextPolicy.NORMAL);
    }

    UnicodeText(TextInput input, club.heiqi.uilib.ui.scene.text.TextPolicy policy) {
        this(input, policy, java.util.Collections.emptyList());
    }

    UnicodeText(
            TextInput input,
            club.heiqi.uilib.ui.scene.text.TextPolicy policy,
            List<InlineBox> inlineBoxes) {
        this.input = input;
        for (InlineBox box : inlineBoxes) boxes.put(box.offset, box);
        for (TextInput.InvalidRange r : input.invalidRanges())
            diagnostics.add(
                    new Diagnostic(
                            Diagnostic.Kind.INVALID_INPUT, r.start, r.end, "无效输入替代为 U+FFFD"));
        StringBuilder out = new StringBuilder();
        int[] offsets = new int[input.text.length() + 1];
        for (int i = 0; i < input.text.length(); ) {
            int start = i, cp = input.text.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == 13
                    && policy.hardBreak
                            == club.heiqi.uilib.ui.scene.text.TextPolicy.HardBreak.PRESERVE) {
                if (i < input.text.length() && input.text.charAt(i) == 10) i++;
                cp = 10;
            } else if (club.heiqi.uilib.ui.scene.text.TextDisplay.controlMarker(cp)
                    || policy.hardBreak
                                    == club.heiqi.uilib.ui.scene.text.TextPolicy.HardBreak.MARKER
                            && club.heiqi.uilib.ui.scene.text.TextDisplay.hardBreak(cp)) {
                diagnostics.add(
                        new Diagnostic(
                                Diagnostic.Kind.CONTROL_MARKER,
                                input.sourceStart(start),
                                input.sourceEnd(i - 1),
                                "控制符 U+"
                                        + Integer.toHexString(cp).toUpperCase(java.util.Locale.ROOT)
                                        + " 显示标记"));
            }
            cp = club.heiqi.uilib.ui.scene.text.TextDisplay.codePoint(cp, policy.hardBreak);
            offsets[out.length()] = start;
            if (cp > 0xffff) offsets[out.length() + 1] = start;
            out.appendCodePoint(cp);
        }
        offsets[out.length()] = input.text.length();
        display = out.toString();
        logical = display.length() == input.text.length()
                ? offsets : java.util.Arrays.copyOf(offsets, display.length() + 1);
    }

    int source(int offset) {
        return input.sourceRight(logical[offset]);
    }

    int sourceEnd(int offset) {
        return logical[offset] == 0 ? 0 : input.sourceEnd(logical[offset] - 1);
    }

    List<Unit> units(int start, int end, UnicodeGraphemes.Profile profile) {
        EmojiData emojiData = profile.emoji;
        String text = display.substring(start, end);
        // 源边界与显示位置都单调递增。折叠 CRLF 时只推进一次游标，
        // 代理对的两个 UTF-16 位置仍只在首位置接受边界。
        int base = logical[start];
        int[] source = profile.boundaries(input.text.substring(base, logical[end]));
        BitSet boundaries = new BitSet(text.length() + 1);
        int cursor = 0;
        for (int d = start; d <= end; d++) {
            int position = logical[d] - base;
            while (cursor < source.length && source[cursor] < position) cursor++;
            if (cursor < source.length && source[cursor] == position) {
                boundaries.set(d - start);
                cursor++;
            }
            if (d < end && !boxes.isEmpty() && boxes.containsKey(logical[d])) {
                boundaries.set(d - start);
                boundaries.set(d - start + 1);
            }
        }

        List<Unit> result = new ArrayList<>(source.length - 1);
        int previousScript = UScript.COMMON;
        for (int a = 0; a < text.length(); ) {
            int b = boundaries.nextSetBit(a + 1);
            int script = UScript.COMMON;
            boolean emoji = false, vs15 = false, vs16 = false, emojiLike = false;
            for (int i = a; i < b; ) {
                int cp = text.codePointAt(i);
                i += Character.charCount(cp);
                int s = UScript.getScript(cp);
                if (s != UScript.COMMON && s != UScript.INHERITED && script == UScript.COMMON)
                    script = s;
                emoji |= emojiData.isDefaultEmoji(cp) || cp == 0x20e3;
                emojiLike |= emojiData.isEmoji(cp);
                vs15 |= cp == 0xfe0e;
                vs16 |= cp == 0xfe0f;
            }
            // 独立 inherited 标记沿前一实际 script，空格与标点保留原范围边界。
            int first = text.codePointAt(a);
            if (script == UScript.COMMON
                    && (UCharacter.getType(first) == UCharacter.NON_SPACING_MARK
                            || UCharacter.getType(first) == UCharacter.COMBINING_SPACING_MARK))
                script = previousScript;
            if (script != UScript.COMMON) previousScript = script;
            Unit unit =
                    new Unit(
                            start + a,
                            start + b,
                            script,
                            !vs15 && (vs16 && emojiLike || emoji),
                            emojiLike);
            if (!boxes.isEmpty()) unit.inlineBox = boxes.get(logical[start + a]);
            if (unit.inlineBox != null) previousScript = UScript.COMMON;
            result.add(unit);
            a = b;
        }
        resolveConnectingScripts(result);
        return result;
    }

    /** Common tatweel/连接控制必须留在必要 word 脚本范围；空格仍是范围边界。 */
    private void resolveConnectingScripts(List<Unit> units) {
        int[] following = new int[units.size()];
        int script = UScript.COMMON;
        for (int i = units.size() - 1; i >= 0; i--) {
            Unit u = units.get(i);
            following[i] = script;
            if (u.inlineBox != null) {
                script = UScript.COMMON;
                continue;
            }
            if (UCharacter.isUWhiteSpace(display.codePointAt(u.start))) script = UScript.COMMON;
            else if (u.script != UScript.COMMON && u.script != UScript.INHERITED) script = u.script;
        }
        script = UScript.COMMON;
        BitSet extensions = new BitSet();
        for (int i = 0; i < units.size(); i++) {
            Unit u = units.get(i);
            int cp = display.codePointAt(u.start);
            if (u.inlineBox != null) {
                script = UScript.COMMON;
                continue;
            }
            if (UCharacter.isUWhiteSpace(cp)) {
                script = UScript.COMMON;
                continue;
            }
            if (u.script == UScript.COMMON && !u.emojiLike) {
                boolean causer =
                        UCharacter.getIntPropertyValue(cp, UProperty.JOINING_TYPE)
                                == UCharacter.JoiningType.JOIN_CAUSING;
                int type = UCharacter.getType(cp);
                if (causer
                        || type == UCharacter.NON_SPACING_MARK
                        || type == UCharacter.COMBINING_SPACING_MARK) {
                    extensions.clear();
                    UScript.getScriptExtensions(cp, extensions);
                    if (script != UScript.COMMON
                            && (extensions.get(script)
                                    || UScript.getScript(cp) == UScript.INHERITED))
                        u.script = script;
                    else if (following[i] != UScript.COMMON
                            && (extensions.get(following[i])
                                    || UScript.getScript(cp) == UScript.INHERITED))
                        u.script = following[i];
                }
            }
            if (u.script != UScript.COMMON && u.script != UScript.INHERITED) script = u.script;
        }
    }

    /** 应急断行也保留LB11/12/12a，GL前的SP/BA/HY例外不能误当成WJ双方禁断。 */
    static boolean prohibitsBreak(String text, int boundary) {
        int left =
                UCharacter.getIntPropertyValue(
                        text.codePointBefore(boundary), UProperty.LINE_BREAK);
        int right =
                UCharacter.getIntPropertyValue(text.codePointAt(boundary), UProperty.LINE_BREAK);
        if (left == UCharacter.LineBreak.WORD_JOINER || right == UCharacter.LineBreak.WORD_JOINER)
            return true;
        if (left == UCharacter.LineBreak.GLUE) return true;
        return right == UCharacter.LineBreak.GLUE
                && left != UCharacter.LineBreak.SPACE
                && left != UCharacter.LineBreak.BREAK_AFTER
                && left != UCharacter.LineBreak.HYPHEN;
    }

    static boolean invisible(int cp) {
        return UCharacter.hasBinaryProperty(cp, UProperty.DEFAULT_IGNORABLE_CODE_POINT)
                || UCharacter.hasBinaryProperty(cp, UProperty.BIDI_CONTROL);
    }

    static boolean visible(String text, int start, int end) {
        for (int i = start; i < end; ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (!invisible(cp)) return true;
        }
        return false;
    }

    static boolean complex(int script) {
        String s = UScript.getShortName(script);
        return "Arab Syrc Thaa Nkoo Mand Adlm Deva Beng Guru Gujr Orya Taml Telu Knda Mlym Sinh Thai Laoo Mymr Khmr Bali Java"
                        .contains(s)
                && script != UScript.COMMON
                && script != UScript.INHERITED;
    }

    static final class Unit {
        final int start, end;
        int script;
        final boolean emoji, emojiLike;
        FontSource source;
        InlineBox inlineBox;
        club.heiqi.uilib.ui.scene.text.TextStyle style, shapeStyle;
        boolean replacement;
        int replacementId;

        Unit(int start, int end, int script, boolean emoji, boolean emojiLike) {
            this.start = start;
            this.end = end;
            this.script = script;
            this.emoji = emoji;
            this.emojiLike = emojiLike;
        }
    }
}
