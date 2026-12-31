package com.study.assistant.document;

import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class SummaryController {

    private static final int PART = 6000;

    private final StudyDocumentRepository documents;
    private final ChatModel chatModel;

    public SummaryController(StudyDocumentRepository documents, ChatModel chatModel) {
        this.documents = documents;
        this.chatModel = chatModel;
    }

    @PostMapping("/api/documents/{id}/summary")
    public Map<String, String> summary(@PathVariable String id, Principal user) {
        StudyDocument document = documents.findById(id)
                .filter(d -> d.owner().equals(user.getName()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        String text = document.content();

        // Long files: summarise part by part until the notes fit in one request
        for (int round = 0; round < 3 && text.length() > PART; round++) {
            List<String> notes = new ArrayList<>();
            for (int start = 0; start < text.length(); start += PART) {
                String part = text.substring(start, Math.min(start + PART, text.length()));
                notes.add(chatModel.call(
                        "Summarise the key points of this text in at most 5 short bullet points:\n\n" + part));
            }
            text = String.join("\n", notes);
        }

        String summary = chatModel.call("""
                Write a study summary of the text below.
                Start with a 2 sentence overview, then list the key points.
                Use only the text.

                """ + text);

        return Map.of("summary", summary);
    }
}