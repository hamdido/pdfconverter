package com.pdfconverter;

import org.yaml.snakeyaml.Yaml;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class MarkdownGenerator {

    private static final java.util.regex.Pattern PAGE_MARKER_LINE = java.util.regex.Pattern.compile("(?i)^<!--\\s*page:\\s*\\d+\\s*-->$");
    private static final java.util.regex.Pattern FOOTNOTE_MARKER_LINE = java.util.regex.Pattern.compile("(?i)^<!--\\s*footnote\\[\\d+\\]:.*-->$");
    
    private final String outputDirectory;
    private final ChapterDetector chapterDetector;
    private BookMetadata bookMetadata;

    public MarkdownGenerator(String outputDirectory) {
        this(outputDirectory, new CompositeChapterDetector());
    }

    public MarkdownGenerator(String outputDirectory, ChapterDetector chapterDetector) {
        this.outputDirectory = outputDirectory;
        this.chapterDetector = chapterDetector;
    }

    public void setBookMetadata(BookMetadata bookMetadata) {
        this.bookMetadata = bookMetadata;
    }

    public void writeChapter(Chapter chapter, String sourceFileName) throws IOException {
        Files.createDirectories(Paths.get(outputDirectory));
        writeMarkdownFile(chapter, sourceFileName);
    }
    
    public int generateMarkdownFiles(String fullText, String sourceFileName) throws IOException {
        Files.createDirectories(Paths.get(outputDirectory));

        // If metadata provides a content end page, treat everything after it as trailing content
        // (e.g. bibliography pages) and append it to the last detected chapter instead of
        // letting chapter detection create a new chapter.
        String trailingText = null;
        if (bookMetadata != null && bookMetadata.getContentEndPage() != null) {
            int endPage = bookMetadata.getContentEndPage();
            String trailingMarker = "<!-- page: " + (endPage + 1) + " -->";
            int trailingIdx = fullText.indexOf(trailingMarker);
            if (trailingIdx != -1) {
                trailingText = fullText.substring(trailingIdx).trim();
                fullText = fullText.substring(0, trailingIdx).trim();
            }
        }

        List<Chapter> chapters = chapterDetector.detectChapters(fullText);
        
        if (chapters.isEmpty()) {
            System.out.println("  - No chapters detected, creating single file");
            chapters.add(new Chapter(1, "Complete Document", fullText));
        }

        if (trailingText != null && !trailingText.isEmpty()) {
            // Create a special chapter for trailing content (Bibliography)
            // We use a special number or flag to indicate it should be named chapter-xx.md
            chapters.add(new Chapter(-1, "Bibliography", trailingText));
            System.out.println("  - Created separate Bibliography chapter");
        }

        for (Chapter chapter : chapters) {
            writeMarkdownFile(chapter, sourceFileName);
        }
        
        return chapters.size();
    }
    
    private void writeMarkdownFile(Chapter chapter, String sourceFileName) throws IOException {
        String fileName;
        if (chapter.getNumber() == -1) {
            fileName = "chapter-xx.md";
        } else {
            fileName = String.format("chapter-%02d.md", chapter.getNumber());
        }
        Path filePath = Paths.get(outputDirectory, fileName);
        
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (bookMetadata != null) {
            metadata.put("title", bookMetadata.getTitle());
            metadata.put("translator", bookMetadata.getTranslator());
            metadata.put("authors", bookMetadata.getAuthors());
            metadata.put("bookSource", bookMetadata.getBookSourcee());
            metadata.put("prepress", bookMetadata.getPrepress());
            metadata.put("publisher", bookMetadata.getPublisher());
            metadata.put("cover", bookMetadata.getCover());
            metadata.put("ISBN", bookMetadata.getISBN());
        }
        metadata.put("chapter", chapter.getTitle());
        metadata.put("chapterNumber", chapter.getNumber());
        metadata.put("source", sourceFileName);
        metadata.put("created", bookMetadata != null ? bookMetadata.getCreated() : LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        
        Yaml yaml = new Yaml();
        String yamlContent = yaml.dump(metadata);
        
        StringBuilder content = new StringBuilder();
        content.append("---\n");
        content.append(yamlContent);
        content.append("---\n\n");
        content.append("# ").append(chapter.getTitle()).append("\n\n");
        String body = chapter.getContent();
        if (chapter.getNumber() > 0) {
            body = reflowWrappedText(body);
        }
        content.append(body);
        
        Files.write(filePath, content.toString().getBytes());
        
        System.out.println("  - Created: " + fileName);
    }

    private String reflowWrappedText(String text) {
        String[] lines = text.split("\\r?\\n");
        int count = 0; int sum = 0;
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            sum += t.length();
            count++;
        }
        double avg = count > 0 ? (double) sum / count : 0.0;

        StringBuilder sb = new StringBuilder();
        String prev = null;
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') sb.append('\n');
                sb.append('\n');
                prev = null;
                continue;
            }

            // Keep page markers and footnote markers as standalone lines (do not merge them into surrounding text).
            if (PAGE_MARKER_LINE.matcher(t).matches() || FOOTNOTE_MARKER_LINE.matcher(t).matches()) {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') sb.append('\n');
                sb.append(t).append('\n');
                // Don't force a new paragraph: the extractor now controls blank lines around markers.
                // Reset wrapping state to avoid joining marker with text.
                prev = null;
                continue;
            }
            if (prev == null) {
                sb.append(t);
                prev = t;
                continue;
            }
            boolean hardBreak = shouldKeepLineBreak(prev, avg);
            if (hardBreak) {
                // If the previous line ended a sentence, this is usually a new paragraph.
                if (endsWithSentenceEnding(prev) && startsLikeNewSentence(t)) {
                    sb.append("\n\n").append(t);
                } else {
                    sb.append('\n').append(t);
                }
            } else {
                if (prev.endsWith("-") || prev.endsWith("‑") || prev.endsWith("\u00AD")) {
                    sb.setLength(sb.length() - 1);
                    sb.append(t);
                } else {
                    sb.append(' ').append(t);
                }
            }
            prev = t;
        }
        return sb.toString().trim();
    }

    private boolean shouldKeepLineBreak(String previousLine, double avgLen) {
        if (previousLine == null || previousLine.isEmpty()) return true;
        char last = previousLine.charAt(previousLine.length() - 1);
        boolean endsWithSentence = ".!?…:".indexOf(last) >= 0;
        boolean shortLine = avgLen > 0 && previousLine.length() < avgLen * 0.6;
        return endsWithSentence || shortLine;
    }

    private boolean endsWithSentenceEnding(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.isEmpty()) return false;
        int i = t.length() - 1;
        while (i >= 0) {
            char c = t.charAt(i);
            if (Character.isWhitespace(c)) { i--; continue; }
            if (")]}\"'”’»".indexOf(c) >= 0) { i--; continue; }
            return ".!?…".indexOf(c) >= 0;
        }
        return false;
    }

    private boolean startsLikeNewSentence(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.isEmpty()) return false;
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
}
