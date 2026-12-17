package com.ikonicit.resource.tracker.utils;

import com.ikonicit.resource.tracker.exception.BadRequestException;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

public final class UploadValidator {

    public static final long MAX_BYTES = 5L * 1024 * 1024;

    private static final String PDF = "application/pdf";
    private static final String DOC = "application/msword";
    private static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    private UploadValidator() {
    }

    /** Throws BadRequestException (HTTP 400) when the file is not an acceptable CV document. */
    public static void validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("A file is required.");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new BadRequestException("File size must be under 5 MB.");
        }
        String ext = extension(file.getOriginalFilename());
        String detected = detect(file);
        if (detected == null || !detected.equals(typeForExtension(ext))) {
            throw new BadRequestException("Only valid PDF, DOC or DOCX files are allowed.");
        }
    }

    /** Content type decided by the server, from the file's own bytes. */
    public static String detectedType(MultipartFile file) {
        String detected = detect(file);
        if (detected == null) {
            throw new BadRequestException("Only valid PDF, DOC or DOCX files are allowed.");
        }
        return detected;
    }

    public static String safeName(MultipartFile file) {
        return sanitizeFileName(file.getOriginalFilename());
    }

    /** Removes any path, keeps letters, digits, dot, dash, underscore and space. */
    public static String sanitizeFileName(String original) {
        String name = original == null ? "" : original;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[^A-Za-z0-9._ -]", "_").replaceAll("\\.{2,}", ".").trim();
        if (name.length() > 100) {
            String ext = extension(name);
            String base = name.substring(0, name.length() - (ext.isEmpty() ? 0 : ext.length() + 1));
            name = base.substring(0, Math.max(1, 100 - ext.length() - 1)) + (ext.isEmpty() ? "" : "." + ext);
        }
        return name.isEmpty() ? "document" : name;
    }

    private static String extension(String filename) {
        if (filename == null) {
            return "";
        }
        int dot = filename.lastIndexOf('.');
        return dot < 0 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static String typeForExtension(String ext) {
        return switch (ext) {
            case "pdf" -> PDF;
            case "doc" -> DOC;
            case "docx" -> DOCX;
            default -> null;
        };
    }

    private static String detect(MultipartFile file) {
        byte[] head = new byte[8];
        int read;
        try (InputStream in = file.getInputStream()) {
            read = in.readNBytes(head, 0, head.length);
        } catch (IOException e) {
            return null;
        }
        if (read >= 5 && head[0] == '%' && head[1] == 'P' && head[2] == 'D' && head[3] == 'F' && head[4] == '-') {
            return PDF;
        }
        if (read >= 4 && head[0] == 'P' && head[1] == 'K' && head[2] == 3 && head[3] == 4) {
            return DOCX;
        }
        if (read >= 8 && (head[0] & 0xFF) == 0xD0 && (head[1] & 0xFF) == 0xCF && (head[2] & 0xFF) == 0x11
                && (head[3] & 0xFF) == 0xE0 && (head[4] & 0xFF) == 0xA1 && (head[5] & 0xFF) == 0xB1
                && (head[6] & 0xFF) == 0x1A && (head[7] & 0xFF) == 0xE1) {
            return DOC;
        }
        return null;
    }
}