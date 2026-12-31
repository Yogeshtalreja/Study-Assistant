package com.study.assistant.document;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ChatTurnRepository extends MongoRepository<ChatTurn, String> {
    List<ChatTurn> findTop5ByOwnerAndConversationIdOrderByCreatedAtDesc(String owner, String conversationId);

}