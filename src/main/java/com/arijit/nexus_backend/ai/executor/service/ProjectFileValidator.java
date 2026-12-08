package com.arijit.nexus_backend.ai.executor.service;

import com.arijit.nexus_backend.ai.response.dto.ResponseSection;
import com.arijit.nexus_backend.ai.response.entity.SectionType;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ProjectFileValidator {
    private ProjectFileValidator() {}

    public static void validate(List<ResponseSection> sections) {
        Set<String> paths = new HashSet<>();
        for (ResponseSection section : sections) {
            if (section.getSectionType() != SectionType.CODE) {
                continue;
            }
            String path = section.getTitle();
            if (path == null || path.isBlank() || path.contains("\\") || path.contains(":")
                    || !paths.add(path) || section.getContent() == null || section.getContent().isBlank()) {
                throw new InvalidProjectException();
            }
            for (String part : path.split("/", -1)) {
                if (part.isBlank() || part.equals(".") || part.equals("..")) {
                    throw new InvalidProjectException();
                }
            }
        }
        if (paths.isEmpty()) {
            throw new InvalidProjectException();
        }
    }

    public static final class InvalidProjectException extends RuntimeException {}
}
