package com.pdfconverter;

public class Chapter {
    private final int number;
    private final String title;
    private final String content;

    public Chapter(int number, String title, String content) {
        this.number = number;
        this.title = title;
        this.content = content;
    }

    public int getNumber() {
        return number;
    }

    public String getTitle() {
        return title;
    }

    public String getContent() {
        return content;
    }
}
