package com.study.assistant.document;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import java.util.stream.Collectors;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;

@RestController
@RequestMapping("/api/documents")
public class StudyDocumentController {

    private final StudyDocumentRepository repository;
    private final DocumentChunkRepository chunkRepository;
    private final EmbeddingModel embeddingModel;
    private final Chunker chunker;
    private final OcrService ocrService = new OcrService();

    public StudyDocumentController(StudyDocumentRepository repository,
                                   DocumentChunkRepository chunkRepository,
                                   EmbeddingModel embeddingModel,
                                   Chunker chunker) {
        this.repository = repository;
        this.chunkRepository = chunkRepository;
        this.embeddingModel = embeddingModel;
        this.chunker = chunker;
    }


    public record NewDocument(@NotBlank String title, @NotBlank String content, List<String> tags) {
    }


    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public StudyDocument create(@Valid @RequestBody NewDocument request) {
        List<String> tags = request.tags() == null ? List.of() : request.tags();
        return repository.save(new StudyDocument(
                null, request.title(), request.content(), tags, Instant.now()));
    }

    @GetMapping
    public List<StudyDocument> list(@RequestParam(required = false) String tag) {
        return tag == null ? repository.findAll() : repository.findByTags(tag);
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public StudyDocument upload(@RequestParam("file") MultipartFile file,
                                @RequestParam(required = false) List<String> tags) throws IOException {
        if (file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File is empty");
        }
        String content = extractText(file);

        return saveWithChunks(new StudyDocument(
                null, file.getOriginalFilename(), content,
                tags == null ? List.of() : tags, Instant.now()));
    }


    private StudyDocument saveWithChunks(StudyDocument document) {
        StudyDocument saved = repository.save(document);
        List<String> parts = chunker.split(saved.content());
        for (int i = 0; i < parts.size(); i++) {
            float[] vector = embeddingModel.embed("search_document: " + parts.get(i));
            chunkRepository.save(new DocumentChunk(null, saved.id(), i, parts.get(i), vector));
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
                text = ocrService.readPdf(file.getBytes());   // scanned PDF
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