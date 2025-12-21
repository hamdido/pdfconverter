package com.pdfconverter;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.pdfbox.pdmodel.PDPage;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.io.File;
import java.io.IOException;
import java.util.*;

public class PdfTextExtractor {

    private static final Pattern PAGE_MARKER_LINE = Pattern.compile("(?i)^<!--\\s*page:\\s*(\\d+)\\s*-->$");

    public String extractText(File pdfFile) throws IOException {
        return extractText(pdfFile, 1);
    }

    public String extractText(File pdfFile, int startPage) throws IOException {
        try (PDDocument document = PDDocument.load(pdfFile)) {
            return extractText(pdfFile, startPage, document.getNumberOfPages());
        }
    }

    // Extract text for a specific page range [startPage, endPage]
    public String extractText(File pdfFile, int startPage, int endPage) throws IOException {
        try (PDDocument document = PDDocument.load(pdfFile)) {
            PositionAwareStripper pas = new PositionAwareStripper();
            pas.setSortByPosition(true);
            pas.setStartPage(startPage);
            pas.setEndPage(Math.max(startPage, endPage));
            pas.getText(document);

            List<String> pageRaw = new ArrayList<>();
            List<float[]> pageFontSizes = new ArrayList<>();
            for (PositionAwareStripper.PageData pd : pas.pages) {
                pageRaw.add(String.join("\n", pd.lines));
                float[] arr = new float[pd.fontSizes.size()];
                for (int i = 0; i < pd.fontSizes.size(); i++) arr[i] = pd.fontSizes.get(i);
                pageFontSizes.add(arr);
            }

            // Find repeated header/footer candidates
            Map<String, Integer> headCount = new HashMap<>();
            Map<String, Integer> footCount = new HashMap<>();
            for (String pageText : pageRaw) {
                String[] lines = pageText.split("\r?\n");
                String first = null, last = null;
                for (String l : lines) {
                    String t = l.trim();
                    if (!t.isEmpty()) { first = t; break; }
                }
                for (int i = lines.length - 1; i >= 0; i--) {
                    String t = lines[i].trim();
                    if (!t.isEmpty()) { last = t; break; }
                }
                if (first != null) headCount.put(normalizeForMatch(first), headCount.getOrDefault(normalizeForMatch(first),0)+1);
                if (last != null) footCount.put(normalizeForMatch(last), footCount.getOrDefault(normalizeForMatch(last),0)+1);
            }

            int threshold = Math.max(3, pageRaw.size() / 10);
            Set<String> toSkip = new HashSet<>();
            for (Map.Entry<String,Integer> e : headCount.entrySet()) if (e.getValue() >= threshold) toSkip.add(e.getKey());
            for (Map.Entry<String,Integer> e : footCount.entrySet()) if (e.getValue() >= threshold) toSkip.add(e.getKey());

            // Second pass: produce normalized output with markdown-style headings (#/##/###)
            StringBuilder sb = new StringBuilder();
            boolean lastTextEndedSentence = true;
            for (int p = 0; p < pageRaw.size(); p++) {
                String pageText = pageRaw.get(p);
                int pageNum = startPage + p;
                String pageNumStr = Integer.toString(pageNum);

                // Page marker: treat as a paragraph/page break only if the previous text ended a sentence.
                appendPageMarker(sb, pageNum, lastTextEndedSentence);

                String[] lines = pageText.split("\r?\n");
                float[] fontSizes = pageFontSizes.get(p);

                // estimate page "occupancy" by longest trimmed line
                int maxLineLen = 0;
                for (String l : lines) {
                    String t = l.trim();
                    if (t.length() > maxLineLen) maxLineLen = t.length();
                }

                boolean firstNonEmptySeen = false;
                boolean skippedPageNumber = false;
                for (int i = 0; i < lines.length; i++) {
                    String raw = lines[i];
                    String line = normalizeLine(raw).trim();
                    if (line.isEmpty()) { sb.append("\n"); continue; }

                    // skip a standalone numeric page number immediately after the page marker
                    if (!skippedPageNumber && line.equals(pageNumStr)) {
                        skippedPageNumber = true;
                        continue;
                    }

                    // strip stray single-letter 'h ' prefix
                    if (line.length() >=2 && (line.charAt(0)=='h' || line.charAt(0)=='H') && Character.isWhitespace(line.charAt(1))) {
                        line = line.substring(2).trim();
                    }
                    line = normalizeLine(line);

                    String norm = normalizeForMatch(line);
                    if (toSkip.contains(norm)) continue;

                    // context helpers
                    boolean prevEmpty = (i == 0) || lines[i-1].trim().isEmpty();
                    boolean nextEmpty = (i + 1 >= lines.length) || lines[i+1].trim().isEmpty();

                    // only try multi-line title if at top of page or previous line empty
                    boolean allowBlock = prevEmpty || (i == 0);
                    if (allowBlock) {
                        // gather up to 5 short lines
                        List<String> block = new ArrayList<>();
                        int j = i;
                        while (j < lines.length && block.size() < 5) {
                            String t = normalizeLine(lines[j]).trim();
                            if (t.isEmpty()) break;
                            if (t.length() > 100) break;
                            // strip leading h
                            if (t.length()>=2 && (t.charAt(0)=='h' || t.charAt(0)=='H') && Character.isWhitespace(t.charAt(1))) t = t.substring(2).trim();
                            t = normalizeLine(t);
                            String[] words = t.split("\\s+");
                            int caps = 0;
                            for (String w : words) if (w.length()>0 && Character.isUpperCase(w.charAt(0))) caps++;
                            double capRatio = words.length>0 ? (double)caps/words.length : 0.0;
                            if (capRatio < 0.35 && t.length()>40) break;
                            // handle hyphenated line joins
                            if (!block.isEmpty()) {
                                String prev = block.get(block.size()-1);
                                if (prev.endsWith("-") || prev.endsWith("‑") || prev.endsWith("\u00AD")) {
                                    // merge without space, remove hyphen
                                    block.set(block.size()-1, prev.substring(0, prev.length()-1) + t);
                                } else {
                                    block.add(t);
                                }
                            } else {
                                block.add(t);
                            }
                            j++;
                        }
                        if (block.size() > 1) {
                            String title = normalizeLine(String.join(" ", block)).trim();
                            double upRatio = computeUpperRatio(title);
                            String prefix = selectHeadingPrefix(title, upRatio, firstNonEmptySeen);
                            if (prefix == null) prefix = "## ";
                            sb.append(prefix).append(title).append("\n\n");
                            firstNonEmptySeen = true;
                            lastTextEndedSentence = true;
                            i = j-1;
                            continue;
                        }
                    }

                    // single-line heading detection with occupancy/neighbor checks and font-size check
                    double upRatio = computeUpperRatio(line);
                    double occupancy = maxLineLen > 0 ? (double) line.length() / maxLineLen : 1.0;
                    boolean occupancyShort = occupancy < 0.85; // line not full width
                    // font-size based: compare line font to median page font
                    float lineFont = (i < fontSizes.length) ? fontSizes[i] : 0f;
                    float medianFont = 0f;
                    if (fontSizes.length > 0) {
                        float[] copy = Arrays.copyOf(fontSizes, fontSizes.length);
                        Arrays.sort(copy);
                        medianFont = copy[copy.length/2];
                    }
                    boolean largerFont = medianFont > 0 && lineFont > medianFont * 1.08;

                    boolean considerAsHeading = largerFont || (occupancyShort && (prevEmpty || nextEmpty)) || upRatio > 0.75 || (!firstNonEmptySeen && upRatio > 0.35);

                    if (considerAsHeading) {
                        String prefix = selectHeadingPrefix(line, upRatio, firstNonEmptySeen);
                        if (prefix != null) {
                            sb.append(prefix).append(line).append("\n\n");
                            firstNonEmptySeen = true;
                            lastTextEndedSentence = true;
                            continue;
                        }
                    }

                    // Paragraph heuristic:
                    // - If a line ends a sentence, the next sentence often starts a new paragraph.
                    // - We use a lightweight look-ahead within the same page.
                    boolean endsSentence = endsWithSentenceEnding(line);
                    String nextNonEmpty = findNextNonEmpty(lines, i + 1);
                    boolean nextLooksNewSentence = nextNonEmpty != null && startsLikeNewSentence(normalizeLine(nextNonEmpty));
                    if (endsSentence && nextLooksNewSentence) {
                        sb.append(line).append("\n\n");
                    } else {
                        sb.append(line).append("\n");
                    }
                    lastTextEndedSentence = endsSentence;
                }
            }

            String out = sb.toString();
            out = convertHToHash(out);
            return out;
        }
    }

    private String convertHToHash(String s) {
        if (s == null) return null;
        Pattern p = Pattern.compile("(?m)^h([1-6])\\.\\s*");
        Matcher m = p.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            int level = 1;
            try { level = Integer.parseInt(m.group(1)); } catch (Exception ignored) {}
            if (level < 1) level = 1; if (level > 6) level = 6;
            String hashes = new String(new char[level]).replace('\0', '#');
            m.appendReplacement(sb, hashes + " ");
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static void appendPageMarker(StringBuilder sb, int pageNum, boolean previousEndedSentence) {
        // Ensure marker is on its own line.
        if (sb.length() == 0) {
            sb.append("<!-- page: ").append(pageNum).append(" -->\n");
            return;
        }

        // Remove any trailing spaces (but not meaningful newlines)
        while (sb.length() > 0) {
            char c = sb.charAt(sb.length() - 1);
            if (c == ' ' || c == '\t' || c == '\r') sb.setLength(sb.length() - 1);
            else break;
        }

        // If previous ended a sentence, make this a visible page break (blank line before and after).
        if (previousEndedSentence) {
            ensureEndsWithNewlines(sb, 2);
            sb.append("<!-- page: ").append(pageNum).append(" -->\n\n");
        } else {
            // Otherwise treat as continuation: no extra blank lines.
            ensureEndsWithNewlines(sb, 1);
            sb.append("<!-- page: ").append(pageNum).append(" -->\n");
        }
    }

    private static void ensureEndsWithNewlines(StringBuilder sb, int newlines) {
        int trailing = 0;
        for (int i = sb.length() - 1; i >= 0; i--) {
            char c = sb.charAt(i);
            if (c == '\n') trailing++;
            else if (c == '\r') continue;
            else break;
        }
        for (int i = trailing; i < newlines; i++) sb.append('\n');
    }

    private static String findNextNonEmpty(String[] lines, int startIdx) {
        for (int i = startIdx; i < lines.length; i++) {
            String t = lines[i];
            if (t == null) continue;
            if (!t.trim().isEmpty()) return t;
        }
        return null;
    }

    private static boolean endsWithSentenceEnding(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.isEmpty()) return false;
        int i = t.length() - 1;
        while (i >= 0) {
            char c = t.charAt(i);
            if (Character.isWhitespace(c)) { i--; continue; }
            // Skip trailing quotes/brackets
            if (")]}\"'”’»".indexOf(c) >= 0) { i--; continue; }
            return ".!?…".indexOf(c) >= 0;
        }
        return false;
    }

    private static boolean startsLikeNewSentence(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.isEmpty()) return false;
        // Ignore structural lines
        if (t.startsWith("#")) return false;
        if (PAGE_MARKER_LINE.matcher(t).matches()) return false;

        int i = 0;
        while (i < t.length()) {
            char c = t.charAt(i);
            if (Character.isWhitespace(c)) { i++; continue; }
            if ("(\"'„“”«»[".indexOf(c) >= 0) { i++; continue; }
            if (Character.isDigit(c)) return true;
            if (Character.isLetter(c)) return Character.isUpperCase(c);
            return false;
        }
        return false;
    }

    private static class PositionAwareStripper extends PDFTextStripper {
        static class PageData {
            List<String> lines = new ArrayList<>();
            List<Float> fontSizes = new ArrayList<>();
        }

        List<PageData> pages = new ArrayList<>();
        // per-page temporary storage (keys sorted top->bottom)
        private final TreeMap<Integer, StringBuilder> lineBuilders = new TreeMap<>();
        private final TreeMap<Integer, Float> lineMaxFont = new TreeMap<>();

        public PositionAwareStripper() throws IOException {
            super();
        }

        @Override
        protected void writeString(String text, List<TextPosition> textPositions) throws IOException {
            if (textPositions == null || textPositions.isEmpty()) return;

            // Use the first token's Y as the line key; PDFTextStripper already segments into words/spaces.
            int y = Math.round(textPositions.get(0).getY());
            StringBuilder sb = lineBuilders.computeIfAbsent(y, ignored -> new StringBuilder());
            sb.append(text);

            float max = 0f;
            for (TextPosition tp : textPositions) {
                float sz = tp.getFontSizeInPt();
                if (sz > max) max = sz;
            }
            Float prev = lineMaxFont.get(y);
            if (prev == null || max > prev) lineMaxFont.put(y, max);
        }

        @Override
        protected void endPage(PDPage page) throws IOException {
            // flush current page data
            PageData pd = new PageData();
            for (Map.Entry<Integer, StringBuilder> e : lineBuilders.entrySet()) {
                String line = e.getValue().toString();
                // normalize spaces
                line = line.replaceAll("\\u00A0", " ");
                line = line.replaceAll("[\\t\\r]+", " ");
                line = line.replaceAll(" *\\u00AD *", "");
                line = line.trim();
                if (line.length() == 0) {
                    pd.lines.add("");
                    pd.fontSizes.add(0f);
                } else {
                    pd.lines.add(line);
                    Float f = lineMaxFont.get(e.getKey());
                    pd.fontSizes.add(f != null ? f : 0f);
                }
            }
            pages.add(pd);
            lineBuilders.clear();
            lineMaxFont.clear();
            super.endPage(page);
        }
    }

    private static String normalizeForMatch(String s) {
        if (s == null) return null;
        String t = s.trim().toLowerCase();
        t = t.replaceAll("[^\\p{L}\\p{N} ]+", "");
        t = t.replaceAll("\\s+", " ");
        return t;
    }

    private static String normalizeLine(String s) {
        if (s == null) return "";
        String t = s;
        t = t.replace('\u00A0', ' ');

        // Remove stray standalone Latin 'h' tokens that appear due to PDF glyph glitches.
        // Common cases:
        // - "мюсюлманите h за" -> "мюсюлманите за"
        // - "... вековете h" -> "... вековете"
        // - "h Сапунът" -> "Сапунът"
        t = t.replaceAll("(?U)(?<=[\\p{IsCyrillic}])\\s+[hH]\\s+(?=[\\p{IsCyrillic}])", " ");
        t = t.replaceAll("(?U)(?<=[\\p{IsCyrillic}])\\s+[hH]\\s*$", "");
        t = t.replaceAll("(?U)^\\s*[hH]\\s+(?=[\\p{IsCyrillic}])", "");
        t = t.replaceAll("(?U)(?<=[\\p{IsCyrillic}])\\s+[hH]\\s*(?=[\\p{Punct}])", "");

        // Also remove when it appears between Cyrillic and a number (e.g. "летци h 1.")
        t = t.replaceAll("(?U)(?<=[\\p{IsCyrillic}])\\s+[hH]\\s+(?=[\\p{N}])", " ");

        // And when it appears after a dash/punctuation and before Cyrillic (e.g. "– h минало")
        t = t.replaceAll("(?U)([\\p{Pd}])\\s*[hH]\\s+(?=[\\p{IsCyrillic}])", "$1 ");

        // And when it appears after punctuation at end-of-line (e.g. "... h")
        t = t.replaceAll("(?U)([\\p{Punct}])\\s+[hH]\\s*$", "$1");

        // Normalize repeated spaces
        t = t.replaceAll("\\s+", " ");
        return t.trim();
    }

    private static double computeUpperRatio(String s) {
        if (s == null || s.length() == 0) return 0.0;
        int letters = 0, uppers = 0;
        for (char c : s.toCharArray()) {
            if (Character.isLetter(c)) {
                letters++;
                if (Character.isUpperCase(c)) uppers++;
            }
        }
        if (letters == 0) return 0.0;
        return (double) uppers / letters;
    }

    private static String selectHeadingPrefix(String line, double upRatio, boolean notFirst) {
        // simple rules: uppercase -> H2, mixed case near top -> H1 for first, else H2
        if (upRatio > 0.85) return "## ";
        if (!notFirst && upRatio > 0.4) return "# ";
        if (upRatio > 0.6) return "## ";
        // fallback: short lines often are headings
        if (line.length() < 40 && upRatio > 0.35) return "## ";
        return null;
    }
}
