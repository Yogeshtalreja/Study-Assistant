package com.study.assistant.document;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "chunks")
public record DocumentChunk(@Id String id, String owner, String documentId, int position,
                            String text, float[] embedding) {
}