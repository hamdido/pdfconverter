package com.pdfconverter;

import com.bookstack.BookStackPublisher;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class PdfToMarkdownConverter {
    
    public static void main(String[] args) {
        if (args.length < 1) {
            System.err.println("Usage: java -jar pdf-to-markdown.jar <input.pdf> [output-directory] [meta.json] [--meta] [--publish|--publish-test] [--publish-mode chapter|page] [--limit N]");
            System.err.println("Example (Stage 1): java -jar pdf-to-markdown.jar book.pdf output/ --meta");
            System.err.println("Example (Stage 2): java -jar pdf-to-markdown.jar book.pdf output/ output/meta.json");
            System.err.println("Example (Publish): java -jar pdf-to-markdown.jar book.pdf output/ --publish");
            System.exit(1);
        }

        String inputPdfPath = args[0];
        String outputDirectory = "output";
        String metaParam = null;
        boolean generateMeta = false;
        boolean publish = false;
        boolean publishTest = false;
        BookStackPublisher.PublishMode publishMode = BookStackPublisher.PublishMode.CHAPTER;
        int publishLimit = 0;

        // Parse remaining args (order-independent)
        for (int i = 1; i < args.length; i++) {
            String a = args[i];
            if (a == null) continue;
            if ("--meta".equalsIgnoreCase(a)) {
                generateMeta = true;
                continue;
            }
            if ("--publish".equalsIgnoreCase(a)) {
                publish = true;
                continue;
            }
            if ("--publish-test".equalsIgnoreCase(a) || "--publishTest".equalsIgnoreCase(a)) {
                publish = true;
                publishTest = true;
                continue;
            }
            if ("--publish-mode".equalsIgnoreCase(a) || "--publishMode".equalsIgnoreCase(a)) {
                if (i + 1 >= args.length) {
                    System.err.println("Error: --publish-mode requires a value (chapter|page)");
                    System.exit(1);
                }
                String mode = args[++i];
                if ("page".equalsIgnoreCase(mode)) {
                    publishMode = BookStackPublisher.PublishMode.PAGE;
                } else {
                    publishMode = BookStackPublisher.PublishMode.CHAPTER;
                }
                continue;
            }
            if ("--limit".equalsIgnoreCase(a)) {
                if (i + 1 >= args.length) {
                    System.err.println("Error: --limit requires a number");
                    System.exit(1);
                }
                try {
                    publishLimit = Integer.parseInt(args[++i]);
                } catch (NumberFormatException nfe) {
                    System.err.println("Error: --limit must be an integer");
                    System.exit(1);
                }
                continue;
            }

            // Positional-ish args
            if (!a.startsWith("--") && outputDirectory.equals("output") && !a.toLowerCase().endsWith(".json")) {
                outputDirectory = a;
                continue;
            }
            if (!a.startsWith("--") && (a.toLowerCase().endsWith(".json") || new File(a).exists())) {
                metaParam = a;
            }
        }

        File pdfFile = new File(inputPdfPath);
        if (!pdfFile.exists()) {
            System.err.println("Error: PDF file not found: " + inputPdfPath);
            System.exit(1);
        }

        try {
            MetadataGenerator metadataGenerator = new MetadataGenerator();

            // Preliminary Stage: Generate meta.json
            if (generateMeta) {
                System.out.println("Starting Preliminary Stage: Metadata Generation...");
                metadataGenerator.generateMetadataFile(pdfFile, outputDirectory);
                return;
            }

            System.out.println("Starting PDF to Markdown conversion...");
            System.out.println("Input PDF: " + inputPdfPath);
            System.out.println("Output directory: " + outputDirectory);

            BookMetadata bookMetadata = null;
            if (metaParam != null && new File(metaParam).exists()) {
                System.out.println("Using metadata from: " + metaParam);
                bookMetadata = metadataGenerator.loadMetadata(metaParam);
            } else {
                File defaultMeta = new File(outputDirectory, "meta.json");
                if (defaultMeta.exists()) {
                    System.out.println("Using metadata from default location: " + defaultMeta.getPath());
                    bookMetadata = metadataGenerator.loadMetadata(defaultMeta.getPath());
                }
            }
            System.out.println();

            // Step 1: Extract text from PDF
            // If user only requested publishing, skip extraction and markdown generation.
            if (publish) {
                System.out.println("Publish-only mode: publishing existing markdown in " + outputDirectory);
                BookStackPublisher publisher = new BookStackPublisher();
                publisher.publish(outputDirectory, publishTest, publishMode, publishLimit);
                System.out.println();
                System.out.println("Publishing completed (publish-only mode).");
                return;
            }
            PdfTextExtractor extractor = new PdfTextExtractor();
            int startPage = (bookMetadata != null) ? bookMetadata.getContentStartPage() : 1;
            Integer endPage = (bookMetadata != null) ? bookMetadata.getContentEndPage() : null;

            // Always extract the full document into extracted.txt (includes front matter and ending pages)
            System.out.println("  - Extracting full document for extracted.txt");
            String fullExtracted = extractor.extractText(pdfFile, 1);

            // Extract the bounded content for chapter generation (if end page provided)
            String extractedText;
            if (endPage != null && endPage >= startPage) {
                System.out.println("  - Extracting pages " + startPage + ".." + endPage + " for chapter generation");
                extractedText = extractor.extractText(pdfFile, startPage, endPage);
            } else {
                System.out.println("  - Extracting from page " + startPage + " to end of document for chapter generation");
                extractedText = extractor.extractText(pdfFile, startPage);
            }
            System.out.println("✓ Step 1: Text extracted from PDF (chapter content length: " + extractedText.length() + " characters)");

            // Write extracted text to a file for inspection
            try {
                Files.createDirectories(Paths.get(outputDirectory));
                Files.write(Paths.get(outputDirectory, "extracted.txt"), fullExtracted.getBytes());
                System.out.println("  - Wrote extracted text to " + Paths.get(outputDirectory, "extracted.txt").toAbsolutePath());
            } catch (Exception ex) {
                System.err.println("  - Warning: could not write extracted text: " + ex.getMessage());
            }

            // Step 2: Convert to Markdown files
            MarkdownGenerator generator = new MarkdownGenerator(outputDirectory);
            if (bookMetadata != null) {
                generator.setBookMetadata(bookMetadata);
            }

            cleanupChapters(outputDirectory);

            // Always generate chapter-00.md as front matter: pages 1..(meta.start-1)
            if (bookMetadata != null) {
                int fmEnd = bookMetadata.getContentStartPage() - 1;
                if (fmEnd >= 1) {
                    String frontMatter = extractor.extractText(pdfFile, 1, fmEnd);
                    generator.writeChapter(new Chapter(0, "Front Matter", frontMatter), pdfFile.getName());
                }
            }

            int chaptersCreated = generator.generateMarkdownFiles(extractedText, pdfFile.getName());
            System.out.println("✓ Step 2: Generated " + chaptersCreated + " markdown file(s)");

            if (publish) {
                System.out.println();
                BookStackPublisher publisher = new BookStackPublisher();
                publisher.publish(outputDirectory, publishTest, publishMode, publishLimit);
            }
            
            System.out.println();
            System.out.println("Conversion completed successfully!");
            System.out.println("Output files are in: " + new File(outputDirectory).getAbsolutePath());

        } catch (Exception e) {
            System.err.println("Error during conversion: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }

    private static void cleanupChapters(String outputDirectory) {
        try {
            Path dir = Paths.get(outputDirectory);
            if (!Files.exists(dir) || !Files.isDirectory(dir)) return;
            int deleted = 0;
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "chapter-*.md")) {
                for (Path p : stream) {
                    try {
                        Files.deleteIfExists(p);
                        deleted++;
                    } catch (IOException ignored) {
                        // best-effort cleanup
                    }
                }
            }
            if (deleted > 0) {
                System.out.println("  - Cleaned up " + deleted + " existing chapter file(s)");
            }
        } catch (Exception ignored) {
            // best-effort cleanup
        }
    }
}
