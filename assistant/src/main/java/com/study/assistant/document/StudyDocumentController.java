package com.study.assistant.document;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/documents")
public class StudyDocumentController {

    public record NewDocument(@NotBlank String title, @NotBlank String content, List<String> tags) {
    }

    private final StudyDocumentRepository repository;
    private final DocumentChunkRepository chunkRepository;
    private final Chunker chunker;
    private final EmbeddingModel embeddingModel;
    private final OcrService ocrService;

    public StudyDocumentController(StudyDocumentRepository repository,
                                   DocumentChunkRepository chunkRepository,
                                   Chunker chunker, EmbeddingModel embeddingModel,
                                   OcrService ocrService) {
        this.repository = repository;
        this.chunkRepository = chunkRepository;
        this.chunker = chunker;
        this.embeddingModel = embeddingModel;
        this.ocrService = ocrService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public StudyDocument create(@Valid @RequestBody NewDocument request, Principal user) {
        List<String> tags = request.tags() == null ? List.of() : request.tags();
        return saveWithChunks(new StudyDocument(null, user.getName(), request.title(),
                request.content(), tags, Instant.now()));
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public StudyDocument upload(@RequestParam("file") MultipartFile file,
                                @RequestParam(required = false) List<String> tags,
                                Principal user) throws IOException {
        if (file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File is empty");
        }
        return saveWithChunks(new StudyDocument(null, user.getName(), file.getOriginalFilename(),
                extractText(file), tags == null ? List.of() : tags, Instant.now()));
    }

    @GetMapping
    public List<StudyDocument> list(@RequestParam(required = false) String tag, Principal user) {
        return tag == null
                ? repository.findByOwner(user.getName())
                : repository.findByOwnerAndTags(user.getName(), tag);
    }

    private StudyDocument saveWithChunks(StudyDocument document) {
        StudyDocument saved = repository.save(document);
        List<String> parts = chunker.split(saved.content());
        for (int i = 0; i < parts.size(); i++) {
            float[] vector = embeddingModel.embed("search_document: " + parts.get(i));
            chunkRepository.save(new DocumentChunk(
                    null, saved.owner(), saved.id(), i, parts.get(i), vector));
        }
        return saved;
    }

    private String extractText(MultipartFile file) throws IOException {
        String name = String.valueOf(file.getOriginalFilename()).toLowerCase();
        String text;
        if (name.endsWith(".pdf")) {
            text = new PagePdfDocumentReader(file.getResource()).get().stream()
                    .map(page -> String.valueOf(page.getText()))
                    .collect(Collectors.joining("\n"));
            if (text.isBlank()) {
                text = ocrService.readPdf(file.getBytes());
            }
        } else if (name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg")) {
            text = ocrService.readImage(file.getBytes());
        } else {
            text = new String(file.getBytes(), StandardCharsets.UTF_8);
        }
        if (text.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No text found in the file");
        }
        return text;
    }
}