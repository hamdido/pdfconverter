package com.bookstack;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.pdfconverter.BookMetadata;
import io.github.cdimascio.dotenv.Dotenv;
import okhttp3.*;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class BookStackPublisher {
    public enum PublishMode {
        CHAPTER, // 1 file = 1 Page (Default)
        PAGE     // 1 file = 1 Chapter, split by <!-- page: N --> into Pages
    }

    private final OkHttpClient client;
    private final Gson gson;
    private final Dotenv dotenv;
    private final String baseUrl;
    private final String tokenId;
    private final String tokenSecret;

    public BookStackPublisher() {
        this.client = new OkHttpClient();
        this.gson = new Gson();
        this.dotenv = Dotenv.configure().ignoreIfMissing().load();
        this.baseUrl = dotenv.get("BOOKSTACK_URL");
        this.tokenId = dotenv.get("BOOKSTACK_TOKEN_ID");
        this.tokenSecret = dotenv.get("BOOKSTACK_TOKEN_SECRET");
    }

    public void publish(String outputDirectory, boolean testMode, PublishMode mode, int chapterLimit) throws IOException {
        if (baseUrl == null || tokenId == null || tokenSecret == null) {
            throw new IOException("BookStack configuration missing in .env file (BOOKSTACK_URL, BOOKSTACK_TOKEN_ID, BOOKSTACK_TOKEN_SECRET)");
        }

        if (testMode) {
            System.out.println("--- TEST MODE: Printing API calls instead of publishing (" + mode + " mode) ---");
        } else {
            System.out.println("Publishing to BookStack (" + mode + " mode): " + baseUrl);
        }
        if (chapterLimit > 0) {
            System.out.println("  - Limiting to first " + chapterLimit + " chapter(s)");
        }

        // 1. Load metadata
        File metaFile = new File(outputDirectory, "meta.json");
        if (!metaFile.exists()) {
            throw new IOException("meta.json not found in " + outputDirectory);
        }
        BookMetadata metadata;
        try (FileReader reader = new FileReader(metaFile)) {
            metadata = gson.fromJson(reader, BookMetadata.class);
        }

        // 2. Find all chapter files
        List<Path> chapterFiles;
        try (Stream<Path> paths = Files.list(Paths.get(outputDirectory))) {
            chapterFiles = paths
                    .filter(p -> p.getFileName().toString().startsWith("chapter-") && p.getFileName().toString().endsWith(".md"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .collect(Collectors.toList());
        }

        if (chapterFiles.isEmpty()) {
            System.out.println("No chapter files found to publish.");
            return;
        }

        if (chapterLimit > 0) {
            chapterFiles = chapterFiles.stream().limit(chapterLimit).collect(Collectors.toList());
        } else if (testMode) {
            chapterFiles = chapterFiles.stream().limit(2).collect(Collectors.toList());
        }

        // 3. Create Book
        int bookId;
        String bookName = metadata.getTitle() != null ? metadata.getTitle() : metadata.getSource();
        String truncatedBookName = truncate(bookName, 255);
        if (testMode) {
            bookId = 999;
            printApiCall("POST", "books", "{\"name\": \"" + truncatedBookName + "\"}");
            System.out.println("✓ [TEST] Would create Book: " + truncatedBookName + " (ID: " + bookId + ")");
        } else {
            bookId = createBook(bookName);
            System.out.println("✓ Created Book: " + truncatedBookName + " (ID: " + bookId + ")");
        }

        // 4. Create Chapters/Pages
        Yaml yaml = new Yaml();
        Pattern pagePattern = Pattern.compile("<!--\\s*page:\\s*(\\d+)\\s*-->");

        // Prepare markdown output directory for test mode
        Path markdownOutDir = null;
        if (testMode) {
            try {
                markdownOutDir = Paths.get(outputDirectory, "markdown");
                Files.createDirectories(markdownOutDir);
            } catch (IOException ioe) {
                System.err.println("Warning: could not create markdown output dir: " + ioe.getMessage());
                markdownOutDir = null;
            }
        }

        for (Path chapterPath : chapterFiles) {
            String content = Files.readString(chapterPath);
            
            // Parse YAML front matter
            String[] parts = content.split("---", 3);
            if (parts.length < 3) continue;
            
            Map<String, Object> frontMatter = yaml.load(parts[1]);
            Object chapterObj = frontMatter.getOrDefault("chapter", 
                                 frontMatter.getOrDefault("title", chapterPath.getFileName().toString()));
            String chapterTitle = String.valueOf(chapterObj);
            String truncatedChapterTitle = truncate(chapterTitle, 255);
            String markdownBody = parts[2].trim();
            
            // Strip the first H1 heading to avoid duplication in BookStack
            markdownBody = markdownBody.replaceFirst("(?m)^#\\s+.*?\\r?\\n+", "");

            if (mode == PublishMode.CHAPTER) {
                // In CHAPTER mode, each file is a single Page in the Book
                String normalized = normalizeMarkdown(markdownBody);
                // Write normalized markdown to markdown folder in test mode
                if (testMode && markdownOutDir != null) {
                    try {
                        String baseName = chapterPath.getFileName().toString();
                        Path out = markdownOutDir.resolve(baseName);
                        Files.writeString(out, normalized, java.nio.charset.StandardCharsets.UTF_8);
                    } catch (IOException ioe) {
                        System.err.println("Warning: could not write test markdown for " + chapterPath + ": " + ioe.getMessage());
                    }
                }
                publishPage(bookId, -1, chapterTitle, normalized, testMode);
            } else {
                // In PAGE mode, each file is a Chapter, split into Pages
                int chapterId;
                if (testMode) {
                    chapterId = 888;
                    printApiCall("POST", "chapters", "{\"book_id\": " + bookId + ", \"name\": \"" + truncatedChapterTitle + "\"}");
                    System.out.println("  ✓ [TEST] Would create Chapter: " + truncatedChapterTitle + " (ID: " + chapterId + ")");
                } else {
                    chapterId = createChapter(bookId, chapterTitle);
                    System.out.println("  ✓ Created Chapter: " + truncatedChapterTitle + " (ID: " + chapterId + ")");
                }

                // Split content into pages
                Matcher matcher = pagePattern.matcher(markdownBody);
                int lastEnd = 0;
                String currentPageName = chapterTitle; // First page takes chapter title
                int pageIndex = 0;
                
                while (matcher.find()) {
                    String segment = markdownBody.substring(lastEnd, matcher.start()).trim();
                    if (!segment.isEmpty()) {
                        String normalizedSeg = normalizeMarkdown(segment);
                        // In test mode write each page segment to markdown folder
                        if (testMode && markdownOutDir != null) {
                            try {
                                String base = chapterPath.getFileName().toString().replaceAll("\\.md$", "");
                                String fname = String.format("%s_page-%s.md", base, matcher.group(1));
                                Path out = markdownOutDir.resolve(fname);
                                Files.writeString(out, normalizedSeg, java.nio.charset.StandardCharsets.UTF_8);
                            } catch (IOException ioe) {
                                System.err.println("Warning: could not write test markdown segment for " + chapterPath + ": " + ioe.getMessage());
                            }
                        }
                        publishPage(bookId, chapterId, currentPageName, normalizedSeg, testMode);
                        pageIndex++;
                    }
                    currentPageName = "Page " + matcher.group(1);
                    lastEnd = matcher.end();
                }
                
                // Last segment
                String lastSegment = markdownBody.substring(lastEnd).trim();
                if (!lastSegment.isEmpty()) {
                    String normalizedSeg = normalizeMarkdown(lastSegment);
                    if (testMode && markdownOutDir != null) {
                        try {
                            String base = chapterPath.getFileName().toString().replaceAll("\\.md$", "");
                            String fname = String.format("%s_page-last.md", base);
                            Path out = markdownOutDir.resolve(fname);
                            Files.writeString(out, normalizedSeg, java.nio.charset.StandardCharsets.UTF_8);
                        } catch (IOException ioe) {
                            System.err.println("Warning: could not write test markdown last segment for " + chapterPath + ": " + ioe.getMessage());
                        }
                    }
                    publishPage(bookId, chapterId, currentPageName, normalizedSeg, testMode);
                }
            }
        }

        if (testMode) {
            System.out.println("--- TEST MODE COMPLETED ---");
        } else {
            System.out.println();
            System.out.println("Publishing completed successfully!");
        }
    }

    private void publishPage(int bookId, int chapterId, String name, String content, boolean testMode) throws IOException {
        String truncatedName = truncate(name, 255);
        if (testMode) {
            JsonObject json = new JsonObject();
            json.addProperty("book_id", bookId);
            if (chapterId != -1) {
                json.addProperty("chapter_id", chapterId);
            }
            json.addProperty("name", truncatedName);
            json.addProperty("markdown", content.substring(0, Math.min(content.length(), 1500)) + "...");
            printApiCall("POST", "pages", json.toString());
            System.out.println((chapterId != -1 ? "    " : "  ") + "✓ [TEST] Would publish Page: " + truncatedName);
        } else {
            createPage(bookId, chapterId, truncatedName, content);
            System.out.println((chapterId != -1 ? "    " : "  ") + "✓ Published Page: " + truncatedName);
        }
    }

    private void printApiCall(String method, String endpoint, String body) {
        String url = baseUrl;
        if (url != null && !url.endsWith("/")) url += "/";
        url += "api/" + endpoint;
        System.out.println("[API CALL] " + method + " " + url);
        System.out.println("[AUTH] Token " + tokenId + ":****");
        System.out.println("[BODY] " + body);
    }

    private int createBook(String name) throws IOException {
        JsonObject json = new JsonObject();
        json.addProperty("name", truncate(name, 255));
        
        String shelfIdStr = dotenv.get("BOOKSTACK_SHELF_ID");
        if (shelfIdStr != null && !shelfIdStr.isEmpty()) {
            try {
                json.addProperty("shelf_id", Integer.parseInt(shelfIdStr));
            } catch (NumberFormatException e) {
                // Ignore invalid shelf ID
            }
        }
        
        String response = post("books", json.toString());
        JsonObject respJson = gson.fromJson(response, JsonObject.class);
        return respJson.get("id").getAsInt();
    }

    private int createChapter(int bookId, String name) throws IOException {
        JsonObject json = new JsonObject();
        json.addProperty("book_id", bookId);
        json.addProperty("name", truncate(name, 255));

        String response = post("chapters", json.toString());
        JsonObject respJson = gson.fromJson(response, JsonObject.class);
        return respJson.get("id").getAsInt();
    }

    private void createPage(int bookId, int chapterId, String name, String markdown) throws IOException {
        JsonObject json = new JsonObject();
        json.addProperty("book_id", bookId);
        if (chapterId != -1) {
            json.addProperty("chapter_id", chapterId);
        }
        json.addProperty("name", truncate(name, 255));
        json.addProperty("markdown", markdown);

        post("pages", json.toString());
    }

    private String truncate(String text, int maxLength) {
        if (text == null) return "";
        if (text.length() <= maxLength) return text;
        return text.substring(0, maxLength - 3) + "...";
    }

    private String normalizeMarkdown(String content) {
        if (content == null) return "";

        // Extract footnotes from HTML comments and collect them
        // Note: footnotes can span multiple lines, so we use DOTALL flag
        List<String> footnotes = new ArrayList<>();
        Pattern footnotePattern = Pattern.compile("<!--\\s*footnote\\[(\\d+)\\]:\\s*(.+?)\\s*-->", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        Matcher footnoteMatcher = footnotePattern.matcher(content);
        while (footnoteMatcher.find()) {
            int num = Integer.parseInt(footnoteMatcher.group(1));
            String text = footnoteMatcher.group(2).replaceAll("\\s+", " ").trim(); // Normalize whitespace
            footnotes.add("[^" + num + "]: " + text);
        }
        
        // Remove footnote comments from content
        content = footnotePattern.matcher(content).replaceAll("");

        // Convert inline footnote references [n] to [^n]
        content = content.replaceAll("\\[(\\d+)\\]", "[^$1]");

        // First pass: handle mid-sentence page breaks by joining text across markers.
        // If the text before a page marker doesn't end with sentence punctuation (. ! ? … :),
        // it means the page break is artificial (happened mid-sentence in the PDF).
        // We join across such markers and clean up whitespace.
        Pattern pageMarkerWithContext = Pattern.compile("([^.!?…:\\n])\\s*\\n\\s*<!--\\s*page:\\s*\\d+\\s*-->\\s*\\n\\s*");
        Matcher m = pageMarkerWithContext.matcher(content);
        StringBuffer sb1 = new StringBuffer();
        while (m.find()) {
            // Join the line before with the line after, preserving the last character of the previous line
            // and adding a space before the next word
            m.appendReplacement(sb1, Matcher.quoteReplacement(m.group(1) + " "));
        }
        m.appendTail(sb1);
        content = sb1.toString();

        // Remove any remaining page markers (sentence-ending cases)
        content = content.replaceAll("(?m)^\\s*<!--\\s*page:\\s*\\d+\\s*-->\\s*$", "");

        // Reflow text and handle Bulgarian hyphenation
        String[] lines = content.split("\\r?\\n");
        StringBuilder sb = new StringBuilder();
        String prevLine = null;

        for (String line : lines) {
            String trimmed = line.trim();
            
            if (trimmed.isEmpty()) {
                // Preserve paragraph breaks
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') {
                    sb.append("\n");
                }
                sb.append("\n");
                prevLine = null;
                continue;
            }

            // Don't reflow headings, lists, or blockquotes
            if (trimmed.startsWith("#") || trimmed.startsWith("- ") || trimmed.startsWith("* ") || 
                trimmed.startsWith(">") || trimmed.matches("^\\d+\\.\\s.*")) {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') {
                    sb.append("\n");
                }
                sb.append(line).append("\n");
                prevLine = null;
                continue;
            }

            if (prevLine == null) {
                // Start of a paragraph
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') {
                    sb.append("\n");
                }
                sb.append(trimmed);
            } else {
                if (isSentenceEnding(prevLine)) {
                    // Sentence endings usually start a new paragraph
                    if (startsLikeNewSentence(trimmed)) {
                        sb.append("\n\n").append(trimmed);
                    } else {
                        sb.append("\n").append(trimmed);
                    }
                } else {
                    // Join with previous line
                    if (prevLine.endsWith("-") || prevLine.endsWith("‑") || prevLine.endsWith("\u00AD")) {
                        sb.setLength(sb.length() - 1);
                        sb.append(trimmed);
                    } else {
                        sb.append(" ").append(trimmed);
                    }
                }
            }
            prevLine = trimmed;
        }

        // Append footnotes at the end
        String result = sb.toString().trim();
        if (!footnotes.isEmpty()) {
            result += "\n\n";
            result += String.join("\n", footnotes);
        }

        return result;
    }

    private boolean startsLikeNewSentence(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.isEmpty()) return false;
        if (t.startsWith("#")) return false;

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

    private boolean isSentenceEnding(String line) {
        if (line == null || line.isEmpty()) return true;
        char last = line.charAt(line.length() - 1);
        return ".!?…:".indexOf(last) >= 0;
    }

    private String post(String endpoint, String jsonBody) throws IOException {
        String url = baseUrl;
        if (!url.endsWith("/")) url += "/";
        url += "api/" + endpoint;

        RequestBody body = RequestBody.create(jsonBody, MediaType.get("application/json; charset=utf-8"));
        Request request = new Request.Builder()
                .url(url)
                .addHeader("Authorization", "Token " + tokenId + ":" + tokenSecret)
                .post(body)
                .build();

        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                String errorBody = response.body() != null ? response.body().string() : "No error body";
                throw new IOException("Unexpected code " + response + ": " + errorBody);
            }
            return response.body().string();
        }
    }
}
