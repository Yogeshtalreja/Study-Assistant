package com.study.assistant.document;

import java.security.Principal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.bson.Document;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

@RestController
public class SearchController {

    private final EmbeddingModel embeddingModel;
    private final ChatModel chatModel;
    private final MongoTemplate mongoTemplate;
    private final ChatTurnRepository turns;

    public SearchController(EmbeddingModel embeddingModel, ChatModel chatModel,
                            MongoTemplate mongoTemplate, ChatTurnRepository turns) {
        this.embeddingModel = embeddingModel;
        this.chatModel = chatModel;
        this.mongoTemplate = mongoTemplate;
        this.turns = turns;
    }

    @GetMapping("/api/search")
    public List<Document> search(@RequestParam String q, Principal user) {
        return find(q, user.getName(), null);
    }

    @GetMapping("/api/ask")
    public Map<String, Object> ask(@RequestParam String q,
                                   @RequestParam(defaultValue = "default") String conversationId,
                                   Principal user) {
        String owner = user.getName();
        String question = standalone(q, owner, conversationId);
        List<Document> sources = relevant(question, owner, null);
        String answer = sources.isEmpty() ? "I don't know" : chatModel.call(prompt(question, sources));
        turns.save(new ChatTurn(null, owner, conversationId, question, answer, Instant.now()));
        return Map.of("answer", answer, "sources", sources);
    }

    @GetMapping(value = "/api/ask/stream", produces = MediaType.APPLICATION_NDJSON_VALUE)
    public Flux<Map<String, Object>> askStream(@RequestParam String q,
                                               @RequestParam(defaultValue = "default") String conversationId, @RequestParam(required = false) List<String> documentIds,
                                               Principal user) {
        String owner = user.getName();
        String question = standalone(q, owner, conversationId);
        List<Document> sources = relevant(question, owner, documentIds);
        Flux<String> tokens = sources.isEmpty()
                ? Flux.just("I don't know")
                : chatModel.stream(prompt(question, sources));
        StringBuilder answer = new StringBuilder();

        Flux<Map<String, Object>> first = Flux.just(Map.<String, Object>of("sources", sources));
        Flux<Map<String, Object>> rest = tokens
                .doOnNext(answer::append)
                .map(token -> Map.<String, Object>of("token", token))
                .doOnComplete(() -> turns.save(new ChatTurn(
                        null, owner, conversationId, question, answer.toString(), Instant.now())));
        return Flux.concat(first, rest);
    }

    private List<Document> find(String question, String owner, List<String> documentIds) {
        List<Double> queryVector = new ArrayList<>();
        for (float value : embeddingModel.embed("search_query: " + question)) {
            queryVector.add((double) value);
        }
        Document filter = new Document("owner", owner);
        if (documentIds != null && !documentIds.isEmpty()) {
            filter.append("documentId", new Document("$in", documentIds));
        }
        Document vectorSearch = new Document("$vectorSearch", new Document()
                .append("index", "vector_index")
                .append("path", "embedding")
                .append("queryVector", queryVector)
                .append("filter", filter)
                .append("numCandidates", 100)
                .append("limit", 5));
        Document project = new Document("$project", new Document()
                .append("_id", 0)
                .append("text", 1)
                .append("score", new Document("$meta", "vectorSearchScore")));
        return mongoTemplate.getCollection("chunks")
                .aggregate(List.of(vectorSearch, project))
                .into(new ArrayList<>());
    }

    private List<Document> relevant(String question, String owner, List<String> documentIds) {
        List<Document> hits = find(question, owner, documentIds);
        double best = hits.isEmpty() ? 0 : hits.get(0).getDouble("score");
        return hits.stream()
                .filter(h -> h.getDouble("score") >= 0.70 && h.getDouble("score") >= best - 0.05)
                .toList();
    }

    private String prompt(String question, List<Document> sources) {
        String context = sources.stream()
                .map(source -> source.getString("text"))
                .collect(Collectors.joining("\n---\n"));
        return """
                Answer the question using only the context below.
                If the answer is not in the context, say "I don't know".

                Context:
                %s

                Question: %s
                """.formatted(context, question);
    }

    private String standalone(String q, String owner, String conversationId) {
        var history = turns.findTop5ByOwnerAndConversationIdOrderByCreatedAtDesc(owner, conversationId);
        if (history.isEmpty()) {
            return q;
        }
        String chat = history.reversed().stream()
                .map(t -> "User: " + t.question() + "\nAssistant: " + t.answer())
                .collect(Collectors.joining("\n"));
        return chatModel.call("""
                Rewrite the last question so it makes sense without the chat history.
                Replace words like "it" or "that" with what they refer to.
                If it is already complete, return it unchanged.
                Reply with the question only.

                Chat history:
                %s

                Last question: %s
                """.formatted(chat, q)).strip();
    }
}