package com.pdfconverter;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Paths;

public class PdfToMarkdownConverter {
    
    public static void main(String[] args) {
        if (args.length < 1) {
            System.err.println("Usage: java -jar pdf-to-markdown.jar <input.pdf> [output-directory] [--meta | meta.json]");
            System.err.println("Example (Stage 1): java -jar pdf-to-markdown.jar book.pdf output/ --meta");
            System.err.println("Example (Stage 2): java -jar pdf-to-markdown.jar book.pdf output/ output/meta.json");
            System.exit(1);
        }

        String inputPdfPath = args[0];
        String outputDirectory = args.length > 1 ? args[1] : "output";
        String metaParam = args.length > 2 ? args[2] : null;

        File pdfFile = new File(inputPdfPath);
        if (!pdfFile.exists()) {
            System.err.println("Error: PDF file not found: " + inputPdfPath);
            System.exit(1);
        }

        try {
            MetadataGenerator metadataGenerator = new MetadataGenerator();

            // Preliminary Stage: Generate meta.json
            if ("--meta".equalsIgnoreCase(metaParam)) {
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
            PdfTextExtractor extractor = new PdfTextExtractor();
            int startPage = (bookMetadata != null) ? bookMetadata.getContentStartPage() : 1;
            String extractedText = extractor.extractText(pdfFile, startPage);
            System.out.println("✓ Step 1: Text extracted from PDF (" + extractedText.length() + " characters)");

            // Write extracted text to a file for inspection
            try {
                Files.createDirectories(Paths.get(outputDirectory));
                Files.write(Paths.get(outputDirectory, "extracted.txt"), extractedText.getBytes());
                System.out.println("  - Wrote extracted text to " + Paths.get(outputDirectory, "extracted.txt").toAbsolutePath());
            } catch (Exception ex) {
                System.err.println("  - Warning: could not write extracted text: " + ex.getMessage());
            }

            // Step 2: Convert to Markdown files
            MarkdownGenerator generator = new MarkdownGenerator(outputDirectory);
            if (bookMetadata != null) {
                generator.setBookMetadata(bookMetadata);
            }
            int chaptersCreated = generator.generateMarkdownFiles(extractedText, pdfFile.getName());
            System.out.println("✓ Step 2: Generated " + chaptersCreated + " markdown file(s)");
            
            System.out.println();
            System.out.println("Conversion completed successfully!");
            System.out.println("Output files are in: " + new File(outputDirectory).getAbsolutePath());

        } catch (Exception e) {
            System.err.println("Error during conversion: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }
}
