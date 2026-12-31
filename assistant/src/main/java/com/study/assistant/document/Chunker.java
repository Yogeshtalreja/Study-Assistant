package com.study.assistant.document;

import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class Chunker {
    private static final int SIZE = 500;
    private static final int OVERLAP = 100;

    public List<String> split(String text) {
        String clean = text
                .replaceAll("[ \\t\\r\\f]+", " ")     // many spaces → one
                .replaceAll(" ?\\n ?", "\n")          // trim around line breaks
                .replaceAll("\\n{3,}", "\n\n")        // many blank lines → one
                .strip();
        List<String> chunks = new ArrayList<>();
        for (int start = 0; start < clean.length(); start += SIZE - OVERLAP) {
            int end = Math.min(start + SIZE, clean.length());
            chunks.add(clean.substring(start, end));
            if (end == clean.length()) break;
        }
        return chunks;
    }
}