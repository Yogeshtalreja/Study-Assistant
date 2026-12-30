package com.study.assistant.document;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface StudyDocumentRepository extends MongoRepository<StudyDocument, String> {


    List<StudyDocument> findByTags(String tag);


}