package com.arijit.nexus_backend.ai.executor.service;

/** Identifies the failing project stage without exposing provider bodies or user prompts. */
public class ProjectGenerationException extends RuntimeException {
    public ProjectGenerationException(String stage, RuntimeException cause) {
        super(stage, cause);
    }
}
