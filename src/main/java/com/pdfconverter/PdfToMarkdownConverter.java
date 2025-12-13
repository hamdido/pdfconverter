package com.pdfconverter;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Paths;

public class PdfToMarkdownConverter {
    
    public static void main(String[] args) {
        if (args.length < 1) {
            System.err.println("Usage: java -jar pdf-to-markdown.jar <input.pdf> [output-directory]");
            System.err.println("Example: java -jar pdf-to-markdown.jar book.pdf output/");
            System.exit(1);
        }

        String inputPdfPath = args[0];
        String outputDirectory = args.length > 1 ? args[1] : "output";

        File pdfFile = new File(inputPdfPath);
        if (!pdfFile.exists()) {
            System.err.println("Error: PDF file not found: " + inputPdfPath);
            System.exit(1);
        }

        try {
            System.out.println("Starting PDF to Markdown conversion...");
            System.out.println("Input PDF: " + inputPdfPath);
            System.out.println("Output directory: " + outputDirectory);
            System.out.println();

            // Step 1: Extract text from PDF
            PdfTextExtractor extractor = new PdfTextExtractor();
            String extractedText = extractor.extractText(pdfFile);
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
