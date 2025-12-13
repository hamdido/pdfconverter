package com.pdfconverter;

import java.util.List;

public interface ChapterDetector {
    List<Chapter> detectChapters(String text);
}
