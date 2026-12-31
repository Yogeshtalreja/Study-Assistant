package com.study.assistant.document;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface DocumentChunkRepository extends MongoRepository<DocumentChunk, String> {

    List<DocumentChunk> findByOwnerAndDocumentIdIn(String owner, List<String> documentIds);

}