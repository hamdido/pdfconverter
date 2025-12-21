package com.pdfconverter;

import com.google.gson.annotations.SerializedName;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

public class BookMetadata {
    private String title;
    private String translator;
    private List<String> authors;
    private String bookSourcee;
    private String prepress;
    private List<String> publisher;
    private String cover;
    private String ISBN;
    private String source;
    
    @SerializedName("pages:")
    private PageInfo pages;
    
    private String created;

    public BookMetadata() {
        this.created = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        this.pages = new PageInfo();
    }

    public static class PageInfo {
        private Integer title;
        private Integer cover;
        private Integer publisher;
        private List<Integer> content;
        
        @SerializedName("preface:")
        private Integer preface;
        
        private Integer start;
        private Integer end;
        private Integer total;
        private Integer bibliography;

        // Getters and Setters
        public Integer getTitle() { return title; }
        public void setTitle(Integer title) { this.title = title; }
        public Integer getCover() { return cover; }
        public void setCover(Integer cover) { this.cover = cover; }
        public Integer getPublisher() { return publisher; }
        public void setPublisher(Integer publisher) { this.publisher = publisher; }
        public List<Integer> getContent() { return content; }
        public void setContent(List<Integer> content) { this.content = content; }
        public Integer getPreface() { return preface; }
        public void setPreface(Integer preface) { this.preface = preface; }
        public Integer getStart() { return start; }
        public void setStart(Integer start) { this.start = start; }
        public Integer getEnd() { return end; }
        public void setEnd(Integer end) { this.end = end; }
        public Integer getTotal() { return total; }
        public void setTotal(Integer total) { this.total = total; }
        public Integer getBibliography() { return bibliography; }
        public void setBibliography(Integer bibliography) { this.bibliography = bibliography; }
    }

    // Getters and Setters
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getTranslator() { return translator; }
    public void setTranslator(String translator) { this.translator = translator; }
    public List<String> getAuthors() { return authors; }
    public void setAuthors(List<String> authors) { this.authors = authors; }
    public String getBookSourcee() { return bookSourcee; }
    public void setBookSourcee(String bookSourcee) { this.bookSourcee = bookSourcee; }
    public String getPrepress() { return prepress; }
    public void setPrepress(String prepress) { this.prepress = prepress; }
    public List<String> getPublisher() { return publisher; }
    public void setPublisher(List<String> publisher) { this.publisher = publisher; }
    public String getCover() { return cover; }
    public void setCover(String cover) { this.cover = cover; }
    public String getISBN() { return ISBN; }
    public void setISBN(String ISBN) { this.ISBN = ISBN; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public PageInfo getPages() { return pages; }
    public void setPages(PageInfo pages) { this.pages = pages; }
    public String getCreated() { return created; }
    public void setCreated(String created) { this.created = created; }

    public int getContentStartPage() {
        return (pages != null && pages.getStart() != null) ? pages.getStart() : 1;
    }

    public Integer getContentEndPage() {
        return (pages != null) ? pages.getEnd() : null;
    }
}
