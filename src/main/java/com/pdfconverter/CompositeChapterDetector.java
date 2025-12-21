package com.pdfconverter;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Detects chapters using page headings first, then falls back to marked headings or TOC parsing.
 * Logic mirrors the previous MarkdownGenerator split method to preserve output.
 */
public class CompositeChapterDetector implements ChapterDetector {

    private static final Pattern CHAPTER_PATTERN = Pattern.compile(
            "(?i)(?:^|\\n)\\s*(?:chapter\\s+\\d+|chapter\\s+[IVXLCDM]+|\\d+\\.\\s+[A-Z])",
            Pattern.MULTILINE
    );
    private static final Pattern HEADING_PATTERN = Pattern.compile(
            "(?m)(?<=\\n|^)\\s*([\\p{Lu}][^\\n]{2,100}?)\\s*(?=\\n\\s*\\n|\\n$)"
    );
    private static final Pattern TOC_ENTRY_PATTERN = Pattern.compile(
            "^\\s*(.+?)\\s*\\.{2,}\\s*(\\d+)\\s*$",
            Pattern.MULTILINE
    );

    @Override
    public List<Chapter> detectChapters(String text) {
        List<Chapter> chapters = detectViaPageHeadings(text);
        if (!chapters.isEmpty()) return chapters;

        chapters = detectViaMarkedHeadings(text);
        if (!chapters.isEmpty()) return chapters;

        return detectViaTocFallback(text);
    }

    private List<Chapter> detectViaPageHeadings(String text) {
        List<Chapter> chapters = new ArrayList<>();
        Pattern pageMarker = Pattern.compile("(?i)<!--\\s*page:\\s*\\d+\\s*-->");
        // Accept Markdown headings emitted by the extractor (e.g. # / ## / ### ...)
        Pattern extractorHeading = Pattern.compile("^(#{1,6})\\s+(.+)$");
        List<Integer> pagePositions = new ArrayList<>();
        List<String> pageTitles = new ArrayList<>();
        Matcher pm = pageMarker.matcher(text);
        while (pm.find()) {
            int markerEnd = pm.end();
            int lookEnd = Math.min(text.length(), markerEnd + 800);
            String snippet = text.substring(markerEnd, lookEnd);
            String[] lines = snippet.split("\\r?\\n");
            for (String ln : lines) {
                String t = ln.trim();
                if (t.isEmpty()) continue;
                Matcher eh = extractorHeading.matcher(t);
                if (eh.matches()) {
                    pagePositions.add(pm.start());
                    pageTitles.add(eh.group(2).trim());
                }
                break;
            }
        }

        if (pagePositions.size() < 2) return Collections.emptyList();

        List<String> tocTitles = extractTocTitles(text);
        int firstPageIdx = findFirstPageIndexFromToc(pageTitles, pagePositions, tocTitles);
        int firstStart = pagePositions.get(firstPageIdx);

        if (firstStart > 0) {
            String frontText = text.substring(0, firstStart).trim();
            if (!frontText.isEmpty()) {
                frontText = frontText.replaceFirst("(?s)^\\s*<!--\\s*page:.*?-->\\s*", "");
                chapters.add(new Chapter(0, "Front Matter", frontText));
            }
        }

        for (int i = firstPageIdx; i < pagePositions.size(); i++) {
            int start = pagePositions.get(i);
            int end = (i + 1 < pagePositions.size()) ? pagePositions.get(i + 1) : text.length();
            String chapterText = text.substring(start, end).trim();
            String title = pageTitles.get(i);
            chapterText = chapterText.replaceFirst("(?s)^\\s*<!--\\s*page:.*?-->\\s*", "");
            chapterText = chapterText.replaceFirst("(?m)^#{1,6}\\s+.*(?:\\r?\\n|$)", "");
            int chapNum = i - firstPageIdx + 1;
            chapters.add(new Chapter(chapNum, title, chapterText.trim()));
        }

        System.out.println("  - Detected " + chapters.size() + " chapter(s) via page headings");
        return chapters;
    }

    private List<String> extractTocTitles(String text) {
        List<String> tocTitles = new ArrayList<>();
        String lower = text.toLowerCase();
        int tocIndex = lower.indexOf("съдържание");
        if (tocIndex == -1) tocIndex = lower.indexOf("contents");
        if (tocIndex != -1) {
            int end = Math.min(text.length(), tocIndex + 4000);
            String tocBlock = text.substring(tocIndex, end);
            String[] lines = tocBlock.split("\\r?\\n");
            int gaps = 0;
            for (String line : lines) {
                Matcher m = TOC_ENTRY_PATTERN.matcher(line);
                if (m.find()) {
                    tocTitles.add(m.group(1).trim());
                    gaps = 0;
                } else {
                    gaps++;
                }
                if (gaps > 8) break;
            }
        }
        return tocTitles;
    }

    private int findFirstPageIndexFromToc(List<String> pageTitles, List<Integer> pagePositions, List<String> tocTitles) {
        int firstPageIdx = 0;
        if (!tocTitles.isEmpty()) {
            for (int i = 0; i < pageTitles.size(); i++) {
                String pt = pageTitles.get(i);
                if (pt == null) continue;
                String normPt = pt.replaceAll("[^\\p{L}\\p{N}\\s]", " ").toLowerCase().trim();
                boolean match = false;
                for (String tt : tocTitles) {
                    String normT = tt.replaceAll("[^\\p{L}\\p{N}\\s]", " ").toLowerCase().trim();
                    if (normT.isEmpty()) continue;
                    if (normPt.contains(normT) || normT.contains(normPt) || normPt.equals(normT)) { match = true; break; }
                }
                if (match) { firstPageIdx = i; break; }
            }
        }
        return firstPageIdx;
    }

    private List<Chapter> detectViaMarkedHeadings(String text) {
        // Split on any markdown heading level (the extractor emits mostly ## not just #)
        Pattern markedHeading = Pattern.compile("(?m)^#{1,6}\\s+(.+)$");
        Matcher mh = markedHeading.matcher(text);
        List<Integer> headingPositions = new ArrayList<>();
        List<String> headingTitles = new ArrayList<>();
        while (mh.find()) {
            headingPositions.add(mh.start());
            headingTitles.add(mh.group(1).trim());
        }

        if (headingPositions.size() >= 2) {
            List<Integer> tocPositions = new ArrayList<>();
            List<String> tocTitles = new ArrayList<>();
            String lower = text.toLowerCase();
            int tocIndex = lower.indexOf("съдържание");
            if (tocIndex == -1) tocIndex = lower.indexOf("contents");
            if (tocIndex != -1) {
                int end = Math.min(text.length(), tocIndex + 15000);
                String tocBlock = text.substring(tocIndex, end);
                String[] lines = tocBlock.split("\\r?\\n");
                int gaps = 0;
                for (String line : lines) {
                    Matcher m = TOC_ENTRY_PATTERN.matcher(line);
                    if (m.find()) {
                        tocTitles.add(m.group(1).trim());
                        gaps = 0;
                    } else {
                        gaps++;
                    }
                    if (gaps > 8) break;
                }
            }

            List<Chapter> chapters = new ArrayList<>();
            if (!tocTitles.isEmpty()) {
                boolean[] used = new boolean[headingTitles.size()];
                int lastIdx = -1;
                for (String tt : tocTitles) {
                    String normT = tt.replaceAll("[^\\p{L}\\p{N}\\s]", " ").toLowerCase().trim();
                    String[] tWords = normT.split("\\s+");
                    int bestIdx = -1; double bestScore = 0.0;
                    for (int h = 0; h < headingTitles.size(); h++) {
                        if (used[h]) continue;
                        if (headingPositions.get(h) <= lastIdx) continue;
                        String hnorm = headingTitles.get(h).replaceAll("[^\\p{L}\\p{N}\\s]", " ").toLowerCase().trim();
                        if (hnorm.isEmpty() || normT.isEmpty()) continue;
                        if (hnorm.contains(normT) || normT.contains(hnorm)) { bestIdx = h; bestScore = 1.0; break; }
                        Set<String> sw = new HashSet<>(Arrays.asList(hnorm.split("\\s+")));
                        int common = 0; for (String w : tWords) if (sw.contains(w)) common++;
                        double score = (double) common / Math.max(1, Math.min(sw.size(), tWords.length));
                        if (score > bestScore) { bestScore = score; bestIdx = h; }
                    }
                    if (bestIdx >= 0 && bestScore >= 0.20) {
                        tocPositions.add(headingPositions.get(bestIdx));
                        tocTitles.set(tocPositions.size()-1, headingTitles.get(bestIdx));
                        used[bestIdx] = true;
                        lastIdx = headingPositions.get(bestIdx);
                    } else {
                        int pos = text.toLowerCase().indexOf(normT);
                        if (pos >= 0) {
                            int pick = -1; int pickPos = Integer.MAX_VALUE;
                            for (int h = 0; h < headingPositions.size(); h++) {
                                int hp = headingPositions.get(h);
                                if (hp >= pos && !used[h] && hp < pickPos) { pick = h; pickPos = hp; }
                            }
                            if (pick >= 0) {
                                tocPositions.add(headingPositions.get(pick));
                                tocTitles.set(tocPositions.size()-1, headingTitles.get(pick));
                                used[pick] = true;
                                lastIdx = headingPositions.get(pick);
                            }
                        }
                    }
                }

                if (tocPositions.size() >= 2) {
                    for (int i = 0; i < tocPositions.size(); i++) {
                        int start = tocPositions.get(i);
                        int end = (i + 1 < tocPositions.size()) ? tocPositions.get(i + 1) : text.length();
                        String chapterText = text.substring(start, end).trim();
                        String title = (i < tocTitles.size()) ? tocTitles.get(i) : "Chapter " + (i + 1);
                        chapterText = chapterText.replaceFirst("(?s)^#\\s*" + Pattern.quote(title) + "\\s*\\n+", "");
                        chapters.add(new Chapter(i + 1, title, chapterText.trim()));
                    }
                    System.out.println("  - Detected " + chapters.size() + " chapter(s) via TOC-to-heading mapping");
                    return chapters;
                }
            }

            for (int i = 0; i < headingPositions.size(); i++) {
                String title = headingTitles.get(i);
                if (title.length() < 4) continue;
                int start = headingPositions.get(i);
                int end = (i + 1 < headingPositions.size()) ? headingPositions.get(i + 1) : text.length();
                String chapterText = text.substring(start, end).trim();
                chapterText = chapterText.replaceFirst("(?s)^#{1,6}\\s*" + Pattern.quote(title) + "\\s*\\n+", "");
                chapters.add(new Chapter(chapters.size() + 1, title, chapterText.trim()));
            }

            System.out.println("  - Detected " + chapters.size() + " chapter(s) via marked headings (fallback)");
            return chapters;
        }
        return Collections.emptyList();
    }

    private List<Chapter> detectViaTocFallback(String text) {
        List<Chapter> chapters = new ArrayList<>();
        List<Integer> chapterPositions = new ArrayList<>();
        List<String> chapterTitles = new ArrayList<>();

        String lower = text.toLowerCase();
        int tocIndex = lower.indexOf("съдържание");
        if (tocIndex == -1) tocIndex = lower.indexOf("contents");

        if (tocIndex != -1) {
            int end = Math.min(text.length(), tocIndex + 4000);
            String tocBlock = text.substring(tocIndex, end);
            String[] lines = tocBlock.split("\\r?\\n");
            int gaps = 0;
            int tocOffset = 0;
            int lastMatchedPos = -1;
            int searchPos = tocIndex;
            for (String line : lines) {
                Matcher m = TOC_ENTRY_PATTERN.matcher(line);
                if (m.find()) {
                    String title = m.group(1).trim();
                    chapterTitles.add(title);
                    gaps = 0;
                    int abs = text.indexOf(line, searchPos);
                    if (abs >= 0) {
                        lastMatchedPos = abs + line.length();
                        searchPos = lastMatchedPos;
                    } else {
                        searchPos += line.length() + 1;
                    }
                } else {
                    gaps++;
                    searchPos += line.length() + 1;
                }
                tocOffset += line.length() + 1;
                if (gaps > 8) break;
            }

            int contentStart = (lastMatchedPos > 0) ? Math.min(end, lastMatchedPos + 1) : Math.min(end, tocIndex + tocOffset + 1);
            List<Integer> positionsFound = new ArrayList<>();
            for (String title : chapterTitles) {
                int pos = -1;
                if (contentStart < text.length()) pos = text.indexOf(title, contentStart);
                if (pos < 0) pos = text.toLowerCase().indexOf(title.toLowerCase(), contentStart);

                if (pos < 0) {
                    String normTitle = title.replaceAll("[^\\p{L}\\p{N}\\s]", " ").replaceAll("\\s+", " ").trim().toLowerCase();
                    String[] words = normTitle.split("\\s+");
                    if (words.length > 0) {
                        StringBuilder pat = new StringBuilder("(?i)\\b");
                        for (int wi = 0; wi < words.length; wi++) {
                            if (wi > 0) pat.append("\\W+");
                            pat.append(Pattern.quote(words[wi]));
                        }
                        pat.append("\\b");
                        try {
                            Matcher m2 = Pattern.compile(pat.toString()).matcher(text);
                            if (m2.find(contentStart)) pos = m2.start();
                        } catch (Exception ignored) {
                        }
                    }
                }

                if (pos >= 0) {
                    positionsFound.add(pos);
                }
            }

            int last = -1; List<Integer> finalPos = new ArrayList<>();
            for (int p : positionsFound) {
                if (p > last) { finalPos.add(p); last = p; }
            }

            if (finalPos.size() >= 2) {
                chapterPositions.addAll(finalPos);
            }
        }

        if (chapterPositions.isEmpty()) {
            Matcher matcher = CHAPTER_PATTERN.matcher(text);
            while (matcher.find()) {
                chapterPositions.add(matcher.start());
                chapterTitles.add(extractTitleLine(text, matcher.start()));
            }

            if (chapterPositions.size() < 2) {
                Matcher hm2 = HEADING_PATTERN.matcher(text);
                while (hm2.find()) {
                    chapterPositions.add(hm2.start());
                    String g = null;
                    try { g = hm2.group(1); } catch (IllegalStateException ignored) {}
                    chapterTitles.add(g != null ? g.trim() : extractTitleLine(text, hm2.start()));
                }
            }
        }

        if (chapterPositions.isEmpty()) {
            return chapters;
        }

        int n = chapterPositions.size();
        for (int i = 0; i < n; i++) {
            int start = chapterPositions.get(i);
            int end = text.length();
            for (int j = 0; j < n; j++) {
                int p = chapterPositions.get(j);
                if (p > start && p < end) end = p;
            }

            start = Math.max(0, Math.min(start, text.length()));
            end = Math.max(start, Math.min(end, text.length()));

            String chapterText = text.substring(start, end).trim();
            String title = (i < chapterTitles.size()) ? chapterTitles.get(i) : "Chapter " + (i + 1);

            String[] lines2 = chapterText.split("\\r?\\n");
            int s = 0;
            while (s < lines2.length) {
                String ln = lines2[s].trim();
                if (ln.isEmpty()) { s++; continue; }
                if (ln.equals(title) || ln.contains("...") || ln.matches(".*\\.{2,}.*\\d.*") || ln.length() < 6) {
                    s++; continue;
                }
                break;
            }
            if (s > 0) {
                StringBuilder sb = new StringBuilder();
                for (int t = s; t < lines2.length; t++) {
                    sb.append(lines2[t]).append('\n');
                }
                chapterText = sb.toString().trim();
            }

            chapters.add(new Chapter(i + 1, title, chapterText));
        }

        System.out.println("  - Detected " + chapters.size() + " chapter(s)");

        return chapters;
    }

    private String extractTitleLine(String text, int position) {
        int lineStart = text.lastIndexOf('\n', Math.max(0, position - 1));
        if (lineStart == -1) lineStart = 0;
        else lineStart++;

        int lineEnd = text.indexOf('\n', Math.max(0, position + 1));
        if (lineEnd == -1) lineEnd = Math.min(position + 100, text.length());

        int safeStart = Math.max(0, Math.min(lineStart, text.length()));
        int safeEnd = Math.max(safeStart, Math.min(lineEnd, text.length()));

        return text.substring(safeStart, safeEnd).trim();
    }
}
