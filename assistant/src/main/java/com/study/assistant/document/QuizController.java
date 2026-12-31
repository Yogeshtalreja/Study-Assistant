package com.study.assistant.document;

import java.security.Principal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class QuizController {

    public record QuizRequest(List<String> documentIds, int count) {
    }

    public record QA(String question, String answer) {
    }

    public record Card(String question, String answer, String file) {
    }

    private final DocumentChunkRepository chunks;
    private final StudyDocumentRepository documents;
    private final ChatModel chatModel;

    public QuizController(DocumentChunkRepository chunks, StudyDocumentRepository documents,
                          ChatModel chatModel) {
        this.chunks = chunks;
        this.documents = documents;
        this.chatModel = chatModel;
    }

    @PostMapping("/api/quiz")
    public List<Card> quiz(@RequestBody QuizRequest request, Principal user) {
        List<DocumentChunk> pool = new ArrayList<>(
                chunks.findByOwnerAndDocumentIdIn(user.getName(), request.documentIds()));
        Collections.shuffle(pool);

        var converter = new BeanOutputConverter<>(QA.class);
        List<Card> cards = new ArrayList<>();
        int wanted = Math.clamp(request.count(), 1, 10);
        int attempts = 0;

        for (DocumentChunk chunk : pool) {
            if (cards.size() == wanted || attempts == wanted * 2) break;
            if (chunk.text().length() < 200) continue;      // skip headings and scraps
            attempts++;

            String reply = chatModel.call("""
                    Write one study question and its short answer from the text below.
                    Ask about an idea or fact, not about page numbers, titles or references.
                    Use only the text.

                    Text:
                    %s

                    %s
                    """.formatted(chunk.text(), converter.getFormat()));
            try {
                QA qa = converter.convert(reply);
                if (qa != null && qa.question() != null && qa.answer() != null) {
                    String file = documents.findById(chunk.documentId())
                            .map(StudyDocument::title).orElse("");
                    cards.add(new Card(qa.question(), qa.answer(), file));
                }
            } catch (RuntimeException badReply) {
                // the model did not return valid JSON: try the next chunk
            }
        }

        if (cards.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT,
                    "Could not create questions from these files");
        }
        return cards;
    }
}