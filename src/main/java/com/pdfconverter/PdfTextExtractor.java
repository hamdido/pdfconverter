package com.pdfconverter;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import java.io.File;
import java.io.IOException;
import java.util.*;

public class PdfTextExtractor {

    public String extractText(File pdfFile) throws IOException {
        return extractText(pdfFile, 1);
    }

    public String extractText(File pdfFile, int startPage) throws IOException {
        try (PDDocument document = PDDocument.load(pdfFile)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);

            int pages = document.getNumberOfPages();
            List<String> pageRaw = new ArrayList<>();

            // First pass: extract raw page text
            for (int p = startPage; p <= pages; p++) {
                stripper.setStartPage(p);
                stripper.setEndPage(p);
                pageRaw.add(stripper.getText(document));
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

            // Second pass: produce normalized output with markdown-style headings (h1./h2./h3.)
            StringBuilder sb = new StringBuilder();
            for (int p = 0; p < pageRaw.size(); p++) {
                String pageText = pageRaw.get(p);
                sb.append("\n<!-- page: ").append(startPage + p).append(" -->\n");

                String[] lines = pageText.split("\r?\n");
                boolean firstNonEmptySeen = false;
                for (int i = 0; i < lines.length; i++) {
                    String raw = lines[i];
                    String line = raw.trim();
                    if (line.isEmpty()) { sb.append("\n"); continue; }

                    // strip stray single-letter 'h ' prefix
                    if (line.length() >=2 && (line.charAt(0)=='h' || line.charAt(0)=='H') && Character.isWhitespace(line.charAt(1))) {
                        line = line.substring(2).trim();
                    }

                    String norm = normalizeForMatch(line);
                    if (toSkip.contains(norm)) continue;

                    // only try multi-line title if at top of page or previous line empty
                    boolean allowBlock = (i==0) || (i>0 && lines[i-1].trim().isEmpty());
                    if (allowBlock) {
                        // gather up to 3 short lines
                        List<String> block = new ArrayList<>();
                        int j = i;
                        while (j < lines.length && block.size() < 5) {
                            String t = lines[j].trim();
                            if (t.isEmpty()) break;
                            if (t.length() > 100) break;
                            // strip leading h
                            if (t.length()>=2 && (t.charAt(0)=='h' || t.charAt(0)=='H') && Character.isWhitespace(t.charAt(1))) t = t.substring(2).trim();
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
                            String title = String.join(" ", block).trim();
                            double upRatio = computeUpperRatio(title);
                            String prefix = selectHeadingPrefix(title, upRatio, firstNonEmptySeen);
                            if (prefix == null) prefix = "h2. ";
                            sb.append(prefix).append(title).append("\n\n");
                            firstNonEmptySeen = true;
                            i = j-1;
                            continue;
                        }
                    }

                    // single-line heading detection
                    double upRatio = computeUpperRatio(line);
                    String prefix = selectHeadingPrefix(line, upRatio, firstNonEmptySeen);
                    if (prefix != null) {
                        sb.append(prefix).append(line).append("\n\n");
                        firstNonEmptySeen = true;
                    } else {
                        sb.append(line).append("\n");
                    }
                }
            }

            System.out.println("  - Extracted text from " + pageRaw.size() + " pages (starting from page " + startPage + ")");
            return sb.toString();
        }
    }


    private double computeUpperRatio(String s) {
        int letters = 0, upper = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (Character.isLetter(ch)) {
                letters++;
                if (Character.isUpperCase(ch)) upper++;
            }
        }
        return letters>0 ? (double)upper/letters : 0.0;
    }

    private String selectHeadingPrefix(String text, double upRatio, boolean firstNonEmptySeen) {
        if (upRatio > 0.75 && text.length() > 2 && text.length() < 200) return "h1. ";
        if (upRatio > 0.5 && text.length() > 2 && text.length() < 200) return "h2. ";
        if (!firstNonEmptySeen && text.length() < 140 && upRatio > 0.35) return "h2. ";
        if (text.length() < 80) {
            String[] words = text.split("\\s+");
            int caps = 0;
            for (String w : words) if (w.length() > 0 && Character.isUpperCase(w.charAt(0))) caps++;
            if (words.length > 0 && (double)caps/words.length >= 0.6) return "h3. ";
        }
        return null;
    }

    private String normalizeForMatch(String s) {
        if (s == null) return "";
        String low = s.toLowerCase();
        low = low.replaceAll("[\\d]", "");
        low = low.replaceAll("[^\\p{L}\\s]", " ");
        low = low.replaceAll("\\s+", " ").trim();
        return low;
    }
}
