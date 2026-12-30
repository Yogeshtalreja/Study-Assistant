package com.study.assistant.document;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.bson.Document;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.MediaType;
import reactor.core.publisher.Flux;


@RestController
public class SearchController {

    private final ChatTurnRepository turns;
    private final EmbeddingModel embeddingModel;
    private final MongoTemplate mongoTemplate;
    private final ChatModel chatModel;

    public SearchController(EmbeddingModel embeddingModel, MongoTemplate mongoTemplate, ChatModel chatModel, ChatTurnRepository turns) {
        this.embeddingModel = embeddingModel;
        this.mongoTemplate = mongoTemplate;
        this.chatModel = chatModel;
        this.turns = turns;
    }

    @GetMapping("/api/search")
    public List<Document> search(@RequestParam String q) {
        List<Double> queryVector = new ArrayList<>();
        for (float value : embeddingModel.embed("search_query: " + q)) {
            queryVector.add((double) value);
        }

        Document vectorSearch = new Document("$vectorSearch", new Document()
                .append("index", "vector_index")
                .append("path", "embedding")
                .append("queryVector", queryVector)
                .append("numCandidates", 100)
                .append("limit", 3));

        Document project = new Document("$project", new Document()
                .append("_id", 0)
                .append("text", 1)
                .append("score", new Document("$meta", "vectorSearchScore")));

        return mongoTemplate.getCollection("chunks")
                .aggregate(List.of(vectorSearch, project))
                .into(new ArrayList<>());
    }


    @GetMapping("/api/ask")
    public Map<String, Object> ask(@RequestParam String q,
                                   @RequestParam(defaultValue = "default") String conversationId) {
        String question = standalone(q, conversationId);

        List<Document> sources = search(question).stream()
                .filter(source -> source.getDouble("score") >= 0.80)
                .toList();

        String answer = "I don't know";
        if (!sources.isEmpty()) {
            String context = sources.stream()
                    .map(source -> source.getString("text"))
                    .collect(Collectors.joining("\n---\n"));

            answer = chatModel.call("""
                Answer the question using only the context below.
                If the answer is not in the context, say "I don't know".

                Context:
                %s

                Question: %s
                """.formatted(context, question));
        }

        turns.save(new ChatTurn(null, conversationId, question, answer, java.time.Instant.now()));
        return Map.of("answer", answer, "sources", sources);
    }

    private String standalone(String q, String conversationId) {
        var history = turns.findTop5ByConversationIdOrderByCreatedAtDesc(conversationId);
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

    @GetMapping(value = "/api/ask/stream", produces = MediaType.APPLICATION_NDJSON_VALUE)
    public Flux<Map<String, Object>> askStream(@RequestParam String q,
                                               @RequestParam(defaultValue = "default") String conversationId) {
        String question = standalone(q, conversationId);

        List<Document> hits = search(question);
        double best = hits.isEmpty() ? 0 : hits.get(0).getDouble("score");
        List<Document> sources = hits.stream()
                .filter(h -> h.getDouble("score") >= 0.70 && h.getDouble("score") >= best - 0.05)
                .toList();

        String context = sources.stream()
                .map(source -> source.getString("text"))
                .collect(Collectors.joining("\n---\n"));

        Flux<String> tokens = sources.isEmpty()
                ? Flux.just("I don't know")
                : chatModel.stream("""
                    Answer the question using only the context below.
                    If the answer is not in the context, say "I don't know".

                    Context:
                    %s

                    Question: %s
                    """.formatted(context, question));

        StringBuilder answer = new StringBuilder();

        Flux<Map<String, Object>> first = Flux.just(Map.<String, Object>of("sources", sources));
        Flux<Map<String, Object>> rest = tokens
                .doOnNext(answer::append)
                .map(token -> Map.<String, Object>of("token", token))
                .doOnComplete(() -> turns.save(new ChatTurn(
                        null, conversationId, question, answer.toString(), java.time.Instant.now())));

        return Flux.concat(first, rest);
    }

}