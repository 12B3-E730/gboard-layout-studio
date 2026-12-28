package com.custom.gboard;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class StudioTextUtils {
    private StudioTextUtils() {}

    private static final Pattern DOMAIN_POPUP_PATTERN =
        Pattern.compile("\\.[a-z0-9-]{2,}(?:\\.[a-z0-9-]{2,})*");
    private static final Pattern COMBINING_MARKS_PATTERN = Pattern.compile("\\p{M}+");
    private static final Pattern NON_SLUG_CHARS_PATTERN = Pattern.compile("[^a-z0-9_]+");
    private static final Pattern EDGE_UNDERSCORES_PATTERN = Pattern.compile("^_+|_+$");
    private static final Pattern VALID_SLUG_PATTERN = Pattern.compile("[a-z0-9_]+");
    private static final String[] SPLITTERS = {",", ";", "|", "/", "~", "\u00a7"};

    public static String smartUpper(String s) {
        if (s == null || s.isEmpty()) return "";
        if (s.startsWith("@") || s.startsWith("?")) return s;
        String work = s.contains("\u00df") ? s.replace("\u00df", "\u1e9e") : s;
        return work.toUpperCase(Locale.ROOT);
    }

    public static String uppercasePopupItem(String s) {
        if (s == null || s.isEmpty()) return "";
        if (s.startsWith("@") || s.startsWith("?")
            || s.startsWith("http://") || s.startsWith("https://")
            || DOMAIN_POPUP_PATTERN.matcher(s).matches()) {
            return s;
        }
        return smartUpper(s);
    }

    public static List<String> uppercasePopupItems(List<String> items) {
        if (items == null) return null;
        List<String> out = new ArrayList<>(items.size());
        for (String it : items) out.add(uppercasePopupItem(it));
        return out;
    }

    public static String[] uppercasePopupArray(String[] items) {
        if (items == null) return null;
        String[] out = new String[items.length];
        for (int i = 0; i < items.length; i++) out[i] = uppercasePopupItem(items[i]);
        return out;
    }

    public static boolean isCombiningMark(int cp) {
        int type = Character.getType(cp);
        return type == Character.NON_SPACING_MARK
            || type == Character.COMBINING_SPACING_MARK
            || type == Character.ENCLOSING_MARK;
    }

    public static boolean isPureCombiningDiacritic(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (!isCombiningMark(cp)) return false;
        }
        return true;
    }

    public static boolean isAllLetters(String s) {
        if (s == null || s.isEmpty()) return false;
        boolean hasLetter = false;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isLetter(cp)) {
                hasLetter = true;
            } else if (!isCombiningMark(cp)) {
                return false;
            }
        }
        return hasLetter || isPureCombiningDiacritic(s);
    }

    /** Returns {cleanData, autoLabelOrNull}. */
    public static String[] splitDiacriticCharAndLabel(String rawChar, String explicitLabel) {
        if (rawChar == null || rawChar.isEmpty()) return new String[] {"", explicitLabel};
        if (rawChar.indexOf('\u25cc') >= 0) {
            String stripped = rawChar.replace("\u25cc", "");
            if (stripped.isEmpty()) {
                return new String[] {rawChar, explicitLabel};
            }
            return new String[] {stripped, explicitLabel != null ? explicitLabel : rawChar};
        }
        if (isPureCombiningDiacritic(rawChar)) {
            if (explicitLabel != null) {
                return new String[] {rawChar, explicitLabel};
            }
            String lbl = (rawChar.indexOf('\u0361') >= 0 || rawChar.indexOf('\u035c') >= 0)
                ? "\u25cc" + rawChar + "\u25cc"
                : "\u25cc" + rawChar;
            return new String[] {rawChar, lbl};
        }
        return new String[] {rawChar, explicitLabel};
    }

    /** Returns {cleanDatas, cleanLabels, hadSpecial}. */
    public static void splitDiacriticPopups(
        List<String> rawPopups,
        List<String> rawLabels,
        List<String> outData,
        List<String> outLabels,
        boolean[] outHasCustom
    ) {
        boolean custom = false;
        for (int i = 0; i < rawPopups.size(); i++) {
            String item = rawPopups.get(i);
            String expLbl = (rawLabels != null && i < rawLabels.size()) ? rawLabels.get(i) : null;
            String[] res = splitDiacriticCharAndLabel(item, expLbl);
            String cleanData = res[0];
            String visLbl = res[1] != null ? res[1] : cleanData;
            if (!visLbl.equals(cleanData)) custom = true;
            outData.add(cleanData);
            outLabels.add(visLbl);
        }
        if (outHasCustom != null && outHasCustom.length > 0) outHasCustom[0] = custom;
    }

    public static String[] resolveCharAction(String charStr) {
        if (charStr == null || charStr.isEmpty()) {
            return new String[] {"PLAIN_TEXT", "COMMIT", ""};
        }
        String dataStr = splitDiacriticCharAndLabel(charStr, null)[0];
        if (dataStr.equals("\u25cc")) {
            return new String[] {"PLAIN_TEXT", "COMMIT", dataStr};
        }
        if (isAllLetters(dataStr)) {
            return new String[] {"ALPHABET", "DECODE", dataStr};
        }
        return new String[] {"PLAIN_TEXT", "COMMIT", dataStr};
    }

    public static String normalizeIntentionToken(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return null;
        String up = s.toUpperCase(Locale.ROOT);
        if ("D".equals(up)) return "DECODE";
        if ("C".equals(up)) return "COMMIT";
        return ("DECODE".equals(up) || "COMMIT".equals(up)) ? up : s;
    }

    public static List<String> normalizeIntentionList(Object rawIntent, String splitter, int popupCount) {
        List<String> rawItems = new ArrayList<>();
        if (rawIntent instanceof List) {
            for (Object o : (List<?>) rawIntent) {
                if (o != null) rawItems.add(o.toString());
            }
        } else if (rawIntent != null) {
            String text = rawIntent.toString().trim();
            if (!text.isEmpty()) {
                String activeSep = (splitter != null && !splitter.isEmpty()) ? splitter : ",";
                String[] parts = text.split(Pattern.quote(activeSep), -1);
                for (String p : parts) rawItems.add(p);
            }
        }
        List<String> tokens = new ArrayList<>();
        for (String it : rawItems) {
            String t = normalizeIntentionToken(it);
            if (t != null) tokens.add(t);
        }
        if (popupCount > 0 && tokens.size() > popupCount) {
            tokens = new ArrayList<>(tokens.subList(0, popupCount));
        }
        if (tokens.size() > 1) {
            Set<String> uniq = new LinkedHashSet<>(tokens);
            if (uniq.size() == 1) {
                return new ArrayList<>(uniq);
            }
        }
        return tokens;
    }

    public static String pickSplitter(List<String> allPopupTokens) {
        if (allPopupTokens == null) return SPLITTERS[0];
        for (String cand : SPLITTERS) {
            boolean clash = false;
            for (String tok : allPopupTokens) {
                if (tok != null && tok.contains(cand)) {
                    clash = true;
                    break;
                }
            }
            if (!clash) return cand;
        }
        for (char c = '\uE000'; c <= '\uE0FF'; c++) {
            String cand = String.valueOf(c);
            boolean clash = false;
            for (String tok : allPopupTokens) {
                if (tok != null && tok.contains(cand)) {
                    clash = true;
                    break;
                }
            }
            if (!clash) return cand;
        }
        return "\uF8FF";
    }

    public static String sanitizeAsciiSlug(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "layout";
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); ) {
            int cp = raw.codePointAt(i);
            i += Character.charCount(cp);
            switch (cp) {
                case '\u0259': // ə
                    sb.append('e');
                    break;
                case '\u00df': // ß
                case '\u1e9e': // ẞ
                    sb.append("ss");
                    break;
                case '\u00f8': // ø
                case '\u00d8': // Ø
                    sb.append('o');
                    break;
                case '\u0142': // ł
                case '\u0141': // Ł
                    sb.append('l');
                    break;
                case '\u00f0': // ð
                case '\u00d0': // Ð
                    sb.append('d');
                    break;
                case '\u00fe': // þ
                case '\u00de': // Þ
                    sb.append("th");
                    break;
                case '\u00e6': // æ
                case '\u00c6': // Æ
                    sb.append("ae");
                    break;
                case '\u0153': // œ
                case '\u0152': // Œ
                    sb.append("oe");
                    break;
                case '\u014b': // ŋ
                case '\u014a': // Ŋ
                    sb.append('n');
                    break;
                case '\u026c': // ɬ
                    sb.append('l');
                    break;
                case '\u03c7': // χ
                    sb.append('x');
                    break;
                case '\ua757': // ꝗ
                    sb.append('q');
                    break;
                case '\u0111': // đ
                case '\u0110': // Đ
                    sb.append('d');
                    break;
                case '\u0127': // ħ
                case '\u0126': // Ħ
                    sb.append('h');
                    break;
                case '\u0131': // ı
                    sb.append('i');
                    break;
                case '\u0294': // ʔ
                case '\u0295': // ʕ
                    break;
                case '\u0263': // ɣ
                    sb.append('g');
                    break;
                case '\u0283': // ʃ
                    sb.append("sh");
                    break;
                case '\u0292': // ʒ
                    sb.append("zh");
                    break;
                case '\u03b8': // θ
                    sb.append("th");
                    break;
                default:
                    sb.appendCodePoint(cp);
                    break;
            }
        }
        String norm = Normalizer.normalize(sb.toString(), Normalizer.Form.NFD);
        String stripped = COMBINING_MARKS_PATTERN.matcher(norm).replaceAll("");
        String lower = stripped.toLowerCase(Locale.ROOT);
        String replaced = NON_SLUG_CHARS_PATTERN.matcher(lower).replaceAll("_");
        String trimmed = EDGE_UNDERSCORES_PATTERN.matcher(replaced).replaceAll("");
        return trimmed.isEmpty() ? "layout" : trimmed;
    }

    public static boolean isValidAsciiSlug(String slug) {
        return slug != null && !slug.isEmpty() && VALID_SLUG_PATTERN.matcher(slug).matches();
    }
}
