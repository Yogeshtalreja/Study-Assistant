package com.study.assistant.document;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "chat_turns")
public record ChatTurn(@Id String id, String owner, String conversationId,
                       String question, String answer, Instant createdAt) {
}