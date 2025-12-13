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
        content.append(chapter.getContent());
        
        Files.write(filePath, content.toString().getBytes());
        
        System.out.println("  - Created: " + fileName);
    }
}
