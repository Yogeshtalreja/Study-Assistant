package com.study.assistant.document;

import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "documents")
public record StudyDocument(
        @Id String id,

        String title,

        String content,

        List<String> tags,

        Instant createdAt
) {
}