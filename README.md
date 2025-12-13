# PDF to Markdown Converter

A Java command-line application that converts PDF books into markdown files with YAML front matter metadata. Each chapter is extracted into a separate markdown file.

## Features

- **Two-step process**: 
  1. Extract text from PDF using Apache PDFBox
  2. Convert extracted text to markdown files with YAML metadata
- Automatic chapter detection
- YAML front matter with metadata (title, chapter number, source, creation date)
- Each chapter in a separate markdown file

## Prerequisites

- Java 11 or higher
- Maven 3.x

## Building

```bash
mvn clean package
```

This creates an executable JAR with all dependencies:
- `target/pdf-to-markdown-1.0-SNAPSHOT-jar-with-dependencies.jar`

## Usage

```bash
java -jar target/pdf-to-markdown-1.0-SNAPSHOT-jar-with-dependencies.jar <input.pdf> [output-directory]
```

### Examples

```bash
# Convert PDF to markdown files in default 'output' directory
java -jar target/pdf-to-markdown-1.0-SNAPSHOT-jar-with-dependencies.jar book.pdf

# Specify custom output directory
java -jar target/pdf-to-markdown-1.0-SNAPSHOT-jar-with-dependencies.jar book.pdf my-chapters/
```

## Output Format

Each chapter is saved as `chapter-XX.md` with the following structure:

```markdown
---
title: Chapter 1
chapter: 1
source: book.pdf
created: 2025-12-13T18:30:00
---

# Chapter 1

[Chapter content here...]
```

## Chapter Detection

The application automatically detects chapters using common patterns:
- "Chapter 1", "Chapter I" (case-insensitive)
- Numbered sections like "1. Introduction"

If no chapters are detected, the entire PDF is saved as a single markdown file.

## Dependencies

- Apache PDFBox 2.0.29 - PDF text extraction
- SnakeYAML 2.0 - YAML front matter generation
