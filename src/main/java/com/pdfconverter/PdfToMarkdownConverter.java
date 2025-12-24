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
            System.err.println("Usage (extract): java -jar pdf-to-markdown.jar <input.pdf> [output-directory] [meta.json] [--extract-only]");
            System.err.println("Usage (from extracted): java -jar pdf-to-markdown.jar --from-extracted [output-directory] [meta.json]");
            System.err.println("Usage (meta): java -jar pdf-to-markdown.jar <input.pdf> [output-directory] --meta");
            System.err.println("Usage (publish): java -jar pdf-to-markdown.jar [output-directory] --publish|--publish-test [--publish-mode chapter|page] [--limit N]");
            System.exit(1);
        }

        String inputPdfPath = null;
        String outputDirectory = "output";
        String metaParam = null;
        boolean generateMeta = false;
        boolean publish = false;
        boolean publishTest = false;
        BookStackPublisher.PublishMode publishMode = BookStackPublisher.PublishMode.CHAPTER;
        int publishLimit = 0;
        boolean extractOnly = false;
        boolean fromExtracted = false;

        // Parse args (order-independent)
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (a == null) continue;
            if ("--meta".equalsIgnoreCase(a)) {
                generateMeta = true;
                continue;
            }
            if ("--extract-only".equalsIgnoreCase(a)) {
                extractOnly = true;
                continue;
            }
            if ("--from-extracted".equalsIgnoreCase(a)) {
                fromExtracted = true;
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
            if (!a.startsWith("--") && a.toLowerCase().endsWith(".pdf") && inputPdfPath == null) {
                inputPdfPath = a;
                continue;
            }
            if (!a.startsWith("--") && outputDirectory.equals("output") && !a.toLowerCase().endsWith(".json") && !a.toLowerCase().endsWith(".pdf")) {
                outputDirectory = a;
                continue;
            }
            if (!a.startsWith("--") && a.toLowerCase().endsWith(".json")) {
                metaParam = a;
            }
        }

        File pdfFile = null;
        if (inputPdfPath != null) {
            pdfFile = new File(inputPdfPath);
            if (!pdfFile.exists()) {
                System.err.println("Error: PDF file not found: " + inputPdfPath);
                System.exit(1);
            }
        }

        if ((generateMeta || extractOnly || (!fromExtracted && !publish)) && pdfFile == null) {
            System.err.println("Error: input PDF is required for this mode.");
            System.err.println("Tip: for stage 2, run: java -jar pdf-to-markdown.jar --from-extracted [output-directory] [meta.json]");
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
            if (inputPdfPath != null) {
                System.out.println("Input PDF: " + inputPdfPath);
            }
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

            // Step 1: Extract text from PDF (skippable when using --from-extracted)
            // If user only requested publishing, skip extraction and markdown generation.
            if (publish) {
                System.out.println("Publish-only mode: publishing existing markdown in " + outputDirectory);
                BookStackPublisher publisher = new BookStackPublisher();
                publisher.publish(outputDirectory, publishTest, publishMode, publishLimit);
                System.out.println();
                System.out.println("Publishing completed (publish-only mode).");
                return;
            }
            String extractedText = null;
            PdfTextExtractor extractor = null;
            int startPage = (bookMetadata != null) ? bookMetadata.getContentStartPage() : 1;
            Integer endPage = (bookMetadata != null) ? bookMetadata.getContentEndPage() : null;

            if (fromExtracted) {
                // Skip PDF extraction entirely — only convert existing extracted.txt into markdown
                System.out.println("from-extracted mode: skipping PDF extraction, will read " + Paths.get(outputDirectory, "extracted.txt").toAbsolutePath());
                try {
                    String full = new String(Files.readAllBytes(Paths.get(outputDirectory, "extracted.txt")));
                    // If metadata provides start/end pages, slice between page markers.
                    // Also include all trailing pages after pages.end (e.g., bibliography pages).
                    if (bookMetadata != null && bookMetadata.getPages() != null && bookMetadata.getPages().getStart() != null) {
                        int sp = bookMetadata.getContentStartPage();
                        Integer ep = bookMetadata.getContentEndPage();

                        String startMarker = "<!-- page: " + sp + " -->";
                        int startIdx = full.indexOf(startMarker);
                        if (startIdx != -1) {
                            // Keep the start page marker in the text so chapter detection doesn't create its own chapter-00.
                            int contentStart = startIdx;
                            int contentEnd = full.length();

                            if (ep != null) {
                                String nextMarker = "<!-- page: " + (ep + 1) + " -->";
                                int nextIdx = full.indexOf(nextMarker, contentStart);
                                if (nextIdx != -1) contentEnd = nextIdx;
                            }

                            String main = full.substring(contentStart, contentEnd);

                            String tail = null;
                            if (ep != null) {
                                String tailMarker = "<!-- page: " + (ep + 1) + " -->";
                                int tIdx = full.indexOf(tailMarker);
                                if (tIdx != -1) {
                                    tail = full.substring(tIdx);
                                }
                            }

                            if (tail != null && tail.trim().length() > 0) {
                                extractedText = (main + "\n\n" + tail).trim();
                            } else {
                                extractedText = main.trim();
                            }
                        } else {
                            System.err.println("Warning: start page marker not found in extracted.txt; using full file for generation.");
                            extractedText = full;
                        }
                    } else {
                        extractedText = full;
                    }
                } catch (IOException ioe) {
                    System.err.println("Error: could not read " + Paths.get(outputDirectory, "extracted.txt") + ": " + ioe.getMessage());
                    System.exit(1);
                }
            } else {
                extractor = new PdfTextExtractor();
                // Extract full document text (will be written to extracted.txt) and bounded chapter content for generation
                System.out.println("  - Extracting full document and chapter-bounded content");
                String fullExtracted = extractor.extractText(pdfFile, 1);

                // Extract the bounded content for chapter generation (if end page provided)
                if (endPage != null && endPage >= startPage) {
                    System.out.println("  - Extracting pages " + startPage + ".." + endPage + " for chapter generation");
                    extractedText = extractor.extractText(pdfFile, startPage, endPage);
                    // Also extract any trailing pages after endPage (e.g. Bibliography) and append them
                    try {
                        String tail = extractor.extractText(pdfFile, endPage + 1);
                        if (tail != null && tail.trim().length() > 0) {
                            // ensure separation
                            extractedText = extractedText + "\n\n" + tail;
                        }
                    } catch (Exception ignored) {
                        // best-effort: if tail extraction fails, continue with bounded content
                    }
                } else {
                    System.out.println("  - Extracting from page " + startPage + " to end of document for chapter generation");
                    extractedText = extractor.extractText(pdfFile, startPage);
                }
                System.out.println("✓ Step 1: Text extracted from PDF (chapter content length: " + extractedText.length() + " characters)");

                // Write only extracted.txt containing the full extracted content (user will edit this)
                try {
                    Files.createDirectories(Paths.get(outputDirectory));
                    Files.write(Paths.get(outputDirectory, "extracted.txt"), fullExtracted.getBytes());
                    System.out.println("  - Wrote extracted text to " + Paths.get(outputDirectory, "extracted.txt").toAbsolutePath());
                } catch (Exception ex) {
                    System.err.println("  - Warning: could not write extracted text: " + ex.getMessage());
                }

                // If the user asked to only extract, stop here and let them edit extracted.txt
                if (extractOnly) {
                    System.out.println();
                    System.out.println("Extraction-only mode complete. Edit '" + Paths.get(outputDirectory, "extracted.txt") + "' as needed, then run with --from-extracted to generate markdown.");
                    return;
                }
            }

            // Step 2: Convert to Markdown files
            // (extractedText is already populated either from the PDF extraction path or read above in from-extracted mode)

            MarkdownGenerator generator = new MarkdownGenerator(outputDirectory);
            if (bookMetadata != null) {
                generator.setBookMetadata(bookMetadata);
            }

            String sourceFileName = (pdfFile != null) ? pdfFile.getName() : "extracted.txt";

            cleanupChapters(outputDirectory);

            // Always generate chapter-00.md as front matter: pages 1..(meta.start-1)
            if (bookMetadata != null) {
                int fmEnd = bookMetadata.getContentStartPage() - 1;
                if (fmEnd >= 1) {
                    String frontMatter = null;
                    if (fromExtracted) {
                        // Build front matter from extracted.txt by slicing up to the start page marker
                        Path fullPath = Paths.get(outputDirectory, "extracted.txt");
                        if (Files.exists(fullPath)) {
                            try {
                                String full = new String(Files.readAllBytes(fullPath));
                                String startMarker = "<!-- page: " + bookMetadata.getContentStartPage() + " -->";
                                int idx = full.indexOf(startMarker);
                                if (idx != -1) {
                                    frontMatter = full.substring(0, idx);
                                } else {
                                    System.err.println("Warning: could not locate start page marker in extracted.txt; chapter-00 will be empty.");
                                    frontMatter = "";
                                }
                            } catch (IOException ioe) {
                                System.err.println("Warning: could not read extracted.txt: " + ioe.getMessage());
                                frontMatter = "";
                            }
                        } else {
                            System.err.println("Warning: extracted.txt not found; cannot generate chapter-00 from extracted files.");
                            frontMatter = "";
                        }
                    } else {
                        if (extractor != null) {
                            frontMatter = extractor.extractText(pdfFile, 1, fmEnd);
                        }
                    }

                    if (frontMatter != null) {
                        generator.writeChapter(new Chapter(0, "Front Matter", frontMatter), sourceFileName);
                    }
                }
            }

            int chaptersCreated = generator.generateMarkdownFiles(extractedText, sourceFileName);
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
