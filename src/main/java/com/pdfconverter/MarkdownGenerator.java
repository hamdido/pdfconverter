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
    
    private final String outputDirectory;
    private final ChapterDetector chapterDetector;

    public MarkdownGenerator(String outputDirectory) {
        this(outputDirectory, new CompositeChapterDetector());
    }

    public MarkdownGenerator(String outputDirectory, ChapterDetector chapterDetector) {
        this.outputDirectory = outputDirectory;
        this.chapterDetector = chapterDetector;
    }
    
    public int generateMarkdownFiles(String fullText, String sourceFileName) throws IOException {
        Files.createDirectories(Paths.get(outputDirectory));
        
        List<Chapter> chapters = chapterDetector.detectChapters(fullText);
        
        if (chapters.isEmpty()) {
            System.out.println("  - No chapters detected, creating single file");
            chapters.add(new Chapter(1, "Complete Document", fullText));
        }
        
        for (Chapter chapter : chapters) {
            writeMarkdownFile(chapter, sourceFileName);
        }
        
        return chapters.size();
    }
    
    private void writeMarkdownFile(Chapter chapter, String sourceFileName) throws IOException {
        String fileName = String.format("chapter-%02d.md", chapter.getNumber());
        Path filePath = Paths.get(outputDirectory, fileName);
        
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("title", chapter.getTitle());
        metadata.put("chapter", chapter.getNumber());
        metadata.put("source", sourceFileName);
        metadata.put("created", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        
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
            if (prev == null) {
                sb.append(t);
                prev = t;
                continue;
            }
            boolean hardBreak = shouldKeepLineBreak(prev, avg);
            if (hardBreak) {
                sb.append('\n').append(t);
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
}
