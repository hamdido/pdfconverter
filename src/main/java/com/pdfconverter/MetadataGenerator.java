package com.pdfconverter;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;

public class MetadataGenerator {

    public void generateMetadataFile(File pdfFile, String outputDirectory) throws IOException {
        BookMetadata metadata = new BookMetadata();
        metadata.setSource(pdfFile.getName());

        try (PDDocument document = PDDocument.load(pdfFile)) {
            System.out.println("--- PDF Document Information ---");
            System.out.println("Pages: " + document.getNumberOfPages());
            System.out.println("Version: " + document.getVersion());
            
            PDDocumentInformation info = document.getDocumentInformation();
            if (info != null) {
                System.out.println("Title: " + info.getTitle());
                System.out.println("Author: " + info.getAuthor());
                System.out.println("Subject: " + info.getSubject());
                System.out.println("Keywords: " + info.getKeywords());
                System.out.println("Creator: " + info.getCreator());
                System.out.println("Producer: " + info.getProducer());
                System.out.println("Creation Date: " + info.getCreationDate());
                System.out.println("Modification Date: " + info.getModificationDate());
                System.out.println("Trapped: " + info.getTrapped());
                
                // Print custom metadata
                for (String key : info.getMetadataKeys()) {
                    System.out.println("Custom [" + key + "]: " + info.getCustomMetadataValue(key));
                }
                System.out.println("--------------------------------");

                metadata.setTitle(info.getTitle());
                if (info.getAuthor() != null) {
                    metadata.setAuthors(Collections.singletonList(info.getAuthor()));
                }
            } else {
                System.out.println("No PDDocumentInformation found.");
                System.out.println("--------------------------------");
            }
            
            // Populate pages info
            metadata.getPages().setTotal(document.getNumberOfPages());
            metadata.getPages().setStart(1); // Default start page
        }

        // Use serializeNulls() to include all fields in the JSON output
        Gson gson = new GsonBuilder().setPrettyPrinting().serializeNulls().create();
        Path outputPath = Paths.get(outputDirectory, "meta.json");
        new File(outputDirectory).mkdirs();

        try (FileWriter writer = new FileWriter(outputPath.toFile())) {
            gson.toJson(metadata, writer);
        }

        System.out.println("✓ Preliminary Stage: Generated " + outputPath.toAbsolutePath());
        System.out.println("  Please review and update meta.json before running the main conversion.");
    }

    public BookMetadata loadMetadata(String metaJsonPath) throws IOException {
        Gson gson = new Gson();
        try (java.io.FileReader reader = new java.io.FileReader(metaJsonPath)) {
            return gson.fromJson(reader, BookMetadata.class);
        }
    }
}
