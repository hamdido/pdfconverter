# PDF to Markdown Converter

A Java command-line application that converts PDF books into markdown files with YAML front matter metadata. Each chapter is extracted into a separate markdown file.

## Features

- **Three-stage process**: 
  1. **Preliminary Stage**: Generate a `meta.json` file with book metadata (title, publisher, content start page).
  2. **User Review**: User reviews and updates `meta.json` to ensure accuracy.
  3. **Conversion Stage**: Extract text from PDF and convert to markdown files using the metadata.
- Automatic chapter detection
- YAML front matter with metadata (book title, publisher, chapter title, chapter number, source, creation date)
- Each chapter in a separate markdown file
- Ability to skip front matter pages by specifying `contentStartPage`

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

### Stage 1: Generate Metadata

First, generate the initial `meta.json` file:

```bash
java -jar target/pdf-to-markdown-1.0-SNAPSHOT-jar-with-dependencies.jar <input.pdf> [output-directory] --meta
```

### Stage 2: Review Metadata

Open the generated `meta.json` in the output directory and update the fields:
- `bookTitle`: The title of the book.
- `publisher`: The publisher name.
- `contentStartPage`: The page number where the actual content (Chapter 1) starts. This helps skip table of contents, preface, etc.

### Stage 3: Convert to Markdown

Run the conversion using the reviewed `meta.json`:

```bash
java -jar target/pdf-to-markdown-1.0-SNAPSHOT-jar-with-dependencies.jar <input.pdf> [output-directory] [path/to/meta.json]
```

If `meta.json` is in the output directory, it will be detected automatically.

### Examples

```bash
# 1. Generate metadata
java -jar target/pdf-to-markdown-1.0-SNAPSHOT-jar-with-dependencies.jar book.pdf output/ --meta

# 2. (User updates output/meta.json)

# 3. Convert to markdown
java -jar target/pdf-to-markdown-1.0-SNAPSHOT-jar-with-dependencies.jar book.pdf output/
```

## Output Format

Each chapter is saved as `chapter-XX.md` with the following structure:

```markdown
---
bookTitle: The Great Gatsby
publisher: Charles Scribner's Sons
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
