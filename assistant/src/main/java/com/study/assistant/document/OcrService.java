package com.study.assistant.document;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class OcrService {

    @Value("${ocr.tesseract:tesseract}")
    private String tesseract;

    @Value("${ocr.language:eng}")
    private String language;

    public String readPdf(byte[] pdf) throws IOException {
        StringBuilder text = new StringBuilder();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFRenderer renderer = new PDFRenderer(document);
            for (int page = 0; page < document.getNumberOfPages(); page++) {
                BufferedImage image = renderer.renderImageWithDPI(page, 300, ImageType.GRAY);
                Path png = Files.createTempFile("page", ".png");
                try {
                    ImageIO.write(image, "png", png.toFile());
                    text.append(run(png.toFile())).append('\n');
                } finally {
                    Files.delete(png);
                }
            }
        }
        return text.toString();
    }

    public String readImage(byte[] bytes) throws IOException {
        Path file = Files.createTempFile("image", ".img");
        try {
            Files.write(file, bytes);
            return run(file.toFile());
        } finally {
            Files.delete(file);
        }
    }

    private String run(File image) throws IOException {
        Process process = new ProcessBuilder(
                tesseract, image.getAbsolutePath(), "stdout", "-l", language)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        String text = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try {
            if (process.waitFor() != 0) {
                throw new IOException("Tesseract failed to read the image");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("OCR was interrupted", e);
        }
        return text;
    }
}