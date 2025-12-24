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
- Writes two extraction files to `output/`:
  - `extracted.txt`: full extracted PDF text (all pages). Edit this file between extraction and markdown generation.
- Generates `chapter-00.md` as **Front Matter** (pages 1..`pages.start-1`)
- Uses `pages.start` / `pages.end` from `meta.json` to bound the main content conversion

## BookStack publishing

This project can publish the generated chapter Markdown files to BookStack.

### .env configuration

Create a `.env` file in the project root (or export environment variables) with:

```bash
BOOKSTACK_URL=https://your-bookstack.example
BOOKSTACK_TOKEN_ID=your-token-id
BOOKSTACK_TOKEN_SECRET=your-token-secret

# Optional: attach created book to a shelf
BOOKSTACK_SHELF_ID=123
```

### Publish after conversion

```bash
mvn -DskipTests package

java -jar target/pdf-to-markdown-1.0-SNAPSHOT-jar-with-dependencies.jar MIO_ic.pdf output --publish
```

Useful options:
- `--publish-test` prints API calls instead of publishing
- `--publish-mode chapter|page` (default `chapter`)
- `--limit N` limits the number of chapter files published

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

Open the generated `meta.json` in the output directory and update the fields as needed.

Key fields used by the converter:
- `pages.start`: first page of the main content
- `pages.end`: last page of the main content

`chapter-00.md` is generated from pages 1..`pages.start-1`.

### Stage 3: Convert to Markdown

Run the conversion using the reviewed `meta.json`:

```bash
java -jar target/pdf-to-markdown-1.0-SNAPSHOT-jar-with-dependencies.jar <input.pdf> [output-directory] [path/to/meta.json]
```

You can now run the conversion in two separate steps if you prefer:

```bash
# Step A: extract text file for review (creates `output/extracted.txt`)
java -jar target/pdf-to-markdown-1.0-SNAPSHOT-jar-with-dependencies.jar book.pdf output/ --extract-only

# (edit `output/extracted.txt` as needed)

# Step B: generate markdown files from the (possibly edited) extracted.txt
java -jar target/pdf-to-markdown-1.0-SNAPSHOT-jar-with-dependencies.jar book.pdf output/ --from-extracted
```

If `meta.json` is in the output directory, it will be detected automatically.

### Examples

```bash
# 1. Generate metadata
java -jar target/pdf-to-markdown-1.0-SNAPSHOT-jar-with-dependencies.jar book.pdf output/ --meta

# 2. (User updates output/meta.json)

# 3. Convert to markdown
java -jar target/pdf-to-markdown-1.0-SNAPSHOT-jar-with-dependencies.jar book.pdf output/

# 4. Convert and publish to BookStack
java -jar target/pdf-to-markdown-1.0-SNAPSHOT-jar-with-dependencies.jar book.pdf output/ --publish
```

## Output Format

Each chapter is saved as `chapter-XX.md` with the following structure:

```markdown
---
title: The Great Gatsby
publisher: Charles Scribner's Sons
chapter: Chapter 1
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


## Converting to epub format
```
pdfconverter % pandoc --from markdown --to epub3 \
  --output output/book.epub \
  --metadata-file=output/pandoc-meta.yaml \
  --epub-cover-image=output/cover_front_small.png \ 
  --toc --toc-depth=2 \
  output/chapter-*.md

```
Footnotes - https://pandoc.org/MANUAL.html#footnotes