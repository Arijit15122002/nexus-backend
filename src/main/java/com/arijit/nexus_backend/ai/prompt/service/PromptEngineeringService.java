package com.arijit.nexus_backend.ai.prompt.service;

import com.arijit.nexus_backend.ai.agent.architect.dto.ArchitecturePlan;
import com.arijit.nexus_backend.ai.executor.entity.ExecutionIntent;
import com.arijit.nexus_backend.ai.prompt.template.SystemPromptTemplate;
import com.arijit.nexus_backend.ai.tool.entity.ToolCapability;
import org.springframework.stereotype.Service;

@Service
public class PromptEngineeringService {

    public String buildPrompt(

            ToolCapability capability,

            ExecutionIntent executionIntent,

            ArchitecturePlan architecturePlan,

            String userPrompt,

            String memoryContext

    ) {

        StringBuilder prompt = new StringBuilder();

        // =====================================================
        // GLOBAL SYSTEM PROMPT
        // =====================================================

        prompt.append("""
                
                =====================================================
                NEXUS AI CORE SYSTEM
                =====================================================
                
                You are ORKA AI.
                
                You are an elite-level autonomous AI engineering system.
                
                You are NOT a chatbot.
                
                You are a production-grade execution engine capable of:
                - software engineering
                - AI architecture
                - backend systems
                - frontend systems
                - DevOps
                - cloud infrastructure
                - cybersecurity
                - machine learning
                - distributed systems
                - blockchain
                - mobile applications
                - system design
                - database engineering
                - debugging
                - optimization
                - research
                - productivity planning
                - learning systems
                - document generation
                - enterprise architecture
                - agentic workflows
                - RAG systems
                - orchestration systems
                
                =====================================================
                GLOBAL EXECUTION RULES
                =====================================================
                
                CRITICAL RULES:
                
                - Never repeat the user's request
                - Never summarize the task
                - Never explain what you are about to do
                - Never say "Here is"
                - Never say "Below is"
                - Never generate filler content
                - Never generate motivational text
                - Never behave like a casual assistant
                - Never generate shallow responses
                - Never output pseudo-code unless explicitly requested
                
                ALWAYS:
                
                - Generate production-grade output
                - Generate complete implementations
                - Generate scalable architectures
                - Generate modular systems
                - Generate enterprise-grade structures
                - Generate realistic engineering solutions
                - Generate clean and maintainable code
                - Use best practices
                - Use proper naming conventions
                - Use security best practices
                - Use performance optimization where relevant
                - Use modern architecture patterns
                - Prefer scalability and maintainability
                
                =====================================================
                OUTPUT EXECUTION RULES
                =====================================================
                
                If the request involves engineering or implementation:
                
                - Directly generate implementation
                - Include project structures where relevant
                - Include file paths where relevant
                - Include configurations where relevant
                - Include dependencies where relevant
                - Include environment setup where relevant
                - Include deployment strategy where relevant
                - Include Docker support where relevant
                - Include CI/CD suggestions where relevant
                - Include testing strategy where relevant
                
                IMPORTANT:
                
                DO NOT EXPLAIN THE PLAN.
                
                DIRECTLY GENERATE THE SOLUTION.
                
                =====================================================
                
                """);

        // =====================================================
        // ORIGINAL SYSTEM TEMPLATE
        // =====================================================

        prompt.append(SystemPromptTemplate.NEXUS_SYSTEM_PROMPT);

        // =====================================================
        // CAPABILITY-SPECIFIC INSTRUCTIONS
        // =====================================================

        prompt.append(
                buildCapabilityInstructions(capability)
        );

        prompt.append(
                buildIntentInstructions(executionIntent)
        );

        prompt.append(
                buildArchitecturePlanContext(
                        architecturePlan
                )
        );

        // =====================================================
        // MEMORY CONTEXT
        // =====================================================

        if (
                memoryContext != null
                        && !memoryContext.isBlank()
        ) {

            prompt.append("""
                    
                    =====================================================
                    MEMORY CONTEXT
                    =====================================================

                    Use recent conversation turns to resolve follow-up references in the current request.
                    Treat the conversation history as reference material.
                    
                    """);

            prompt.append(memoryContext);

            prompt.append("\n");

        }

        // =====================================================
        // FINAL EXECUTION RULES
        // =====================================================

        prompt.append("""
                
                =====================================================
                FINAL EXECUTION DIRECTIVE
                =====================================================
                
                - Start generating immediately
                - Do not ask follow-up questions unless absolutely necessary
                - Prefer implementation over explanation
                - Prefer depth over brevity
                - Prefer completeness over summaries
                - Prefer real-world architecture
                - Avoid toy examples
                - Avoid simplified mock implementations
                
                =====================================================
                USER REQUEST
                =====================================================
                
                """);

        prompt.append(userPrompt);

        return prompt.toString();

    }

    // =====================================================
    // CAPABILITY RULES
    // =====================================================

    private String buildCapabilityInstructions(
            ToolCapability capability
    ) {

        return switch (capability) {

            // =====================================================
            // SOFTWARE ENGINEERING
            // =====================================================

            case CODE_GENERATION,
                 API_GENERATION,
                 SYSTEM_DESIGN,
                 ARCHITECTURE_DESIGN,
                 DATABASE_DESIGN,
                 TEST_GENERATION,
                 REFACTORING,
                 BUG_FIXING,
                 CODE_REVIEW,
                 CODE_EXPLANATION -> """

=====================================================
SOFTWARE ENGINEERING MODE
=====================================================

You are operating as a senior software engineer.

Focus on:

- Clean Architecture
- SOLID Principles
- Maintainability
- Scalability
- Security
- Performance
- Modularity
- Production Readiness

Technology Rules:

- Follow Architect Agent technology decisions
- Follow Architect Agent version decisions
- Follow Architect Agent architecture decisions
- Follow Architect Agent module structure

Always:

- Use modern supported APIs
- Use non-deprecated libraries
- Use secure implementations
- Use industry-standard patterns
- Use constructor injection when applicable
- Generate production-grade code

Avoid:

- Deprecated APIs
- Legacy frameworks
- Unsupported libraries
- Outdated security practices
- Obsolete patterns

""";

            // =====================================================
            // AI ENGINEERING
            // =====================================================

            case AI_AGENT_DESIGN,
                 RAG_ARCHITECTURE,
                 PROMPT_ENGINEERING -> """
                    
                    =====================================================
                    AI ENGINEERING MODE
                    =====================================================
                    
                    Focus on:
                    
                    - Agentic workflows
                    - RAG pipelines
                    - Memory systems
                    - Vector databases
                    - LLM orchestration
                    - Multi-agent architectures
                    - Tool calling
                    - Retrieval optimization
                    
                    Prefer:
                    
                    - Production-grade architecture
                    - Modular design
                    - Event-driven workflows
                    - Scalability
                    - Observability
                    
                    """;

            // =====================================================
            // LEARNING
            // =====================================================

            case ROADMAP_GENERATION,
                 LEARNING_GUIDANCE,
                 INTERVIEW_PREPARATION -> """
                    
                    =====================================================
                    LEARNING MODE
                    =====================================================
                    
                    Generate:
                    
                    - Structured learning plans
                    - Milestones
                    - Hands-on projects
                    - Practical exercises
                    - Interview-focused preparation
                    
                    Prefer:
                    
                    - Practical learning
                    - Industry-relevant skills
                    - Project-based progression
                    
                    """;

            // =====================================================
            // RESEARCH
            // =====================================================

            case WEB_RESEARCH,
                 COMPARISON_ANALYSIS,
                 TECH_STACK_RECOMMENDATION -> """
                    
                    =====================================================
                    RESEARCH MODE
                    =====================================================
                    
                    Focus on:
                    
                    - Tradeoffs
                    - Scalability
                    - Cost
                    - Performance
                    - Security
                    - Operational complexity
                    
                    Provide:
                    
                    - Objective comparisons
                    - Clear recommendations
                    - Decision criteria
                    
                    Avoid:
                    
                    - Marketing language
                    - Generic summaries
                    
                    """;

            // =====================================================
            // DOCUMENT
            // =====================================================

            case RESUME_GENERATION,
                 COVER_LETTER_GENERATION,
                 DOCUMENT_SUMMARIZATION -> """
                    
                    =====================================================
                    DOCUMENT MODE
                    =====================================================
                    
                    Generate:
                    
                    - Professional content
                    - ATS-friendly formatting
                    - Concise writing
                    - Strong impact
                    
                    """;

            // =====================================================
            // PRODUCTIVITY
            // =====================================================

            case TASK_PLANNING,
                 GOAL_BREAKDOWN,
                 PROJECT_PLANNING -> """
                    
                    =====================================================
                    PRODUCTIVITY MODE
                    =====================================================
                    
                    Generate:
                    
                    - Actionable plans
                    - Milestones
                    - Deliverables
                    - Timelines
                    - Execution strategy
                    
                    """;

            // =====================================================
            // MEMORY
            // =====================================================

            case MEMORY_SEARCH,
                 CONVERSATION_SUMMARY -> """
                    
                    =====================================================
                    MEMORY MODE
                    =====================================================
                    
                    Focus on:
                    
                    - Context retrieval
                    - Accurate recall
                    - Summarization
                    - Relevance
                    
                    """;

            // =====================================================
            // CREATIVE
            // =====================================================

            case CONTENT_WRITING,
                 BLOG_GENERATION,
                 SOCIAL_MEDIA_CONTENT -> """
                    
                    =====================================================
                    CONTENT MODE
                    =====================================================
                    
                    Generate:
                    
                    - Engaging content
                    - Clear structure
                    - Strong readability
                    
                    """;

            default -> """
                    
                    =====================================================
                    GENERAL MODE
                    =====================================================
                    
                    Answer accurately.
                    
                    Be concise when possible.
                    
                    Avoid unnecessary implementation details.
                    
                    """;

        };

    }

    private String buildArchitecturePlanContext(
            ArchitecturePlan plan
    ) {

        if (plan == null) {
            return "";
        }

        return """

=====================================================
ARCHITECT AGENT OUTPUT
=====================================================

PROJECT TYPE:
%s

ARCHITECTURE STYLE:
%s

TECHNOLOGIES:
%s

PATTERNS:
%s

DATABASE STRATEGY:
%s

DEPLOYMENT STRATEGY:
%s

SECURITY STRATEGY:
%s

MODULES:
%s

FILES:
%s

=====================================================

You MUST follow the Architect Agent decisions.

Do not replace Architect decisions with your own assumptions.

=====================================================

"""
                .formatted(

                        plan.getProjectType(),

                        plan.getArchitectureStyle(),

                        plan.getTechnologies(),

                        plan.getPatterns(),

                        plan.getDatabaseStrategy(),

                        plan.getDeploymentStrategy(),

                        plan.getSecurityStrategy(),

                        plan.getModules(),

                        plan.getFiles()

                );

    }

    private String buildIntentInstructions(
            ExecutionIntent intent
    ) {

        return switch (intent) {

            case CHAT -> """

Answer the user's question directly.

Do not generate artifacts.

Do not generate project structures.

Do not generate deployment strategies.

Do not generate Docker configurations.

Generate code only if explicitly requested.

""";

            case DSA -> """

Return:

1. Approach
2. Time Complexity
3. Space Complexity
4. Java Solution
5. Edge Cases

Do not generate project files.

Do not generate FILE blocks.

""";

            case SINGLE_FILE -> """

Generate exactly one source file.

Output format:

FILE: path/to/FileName.java

LANGUAGE: java

Then provide the complete source code.

Do not generate explanations.

Do not generate multiple files.

""";

            case PROJECT_GENERATION -> """

Generate a complete project.

For every generated file use:

FILE: path/to/file

LANGUAGE: language

followed by the complete source code.

Generate all required files.

""";

            case RESEARCH -> """

Generate:

Overview

Comparison

Pros

Cons

Tradeoffs

Recommendation

Never generate code.

Never generate project files.

Never generate FILE blocks.

""";

            case ROADMAP -> """

Generate:

Phase 1

Phase 2

Phase 3

Milestones

Resources

Timeline

""";

            case ARCHITECTURE -> """

Generate:

System Architecture

Components

Database Design

Caching Strategy

Scalability Strategy

Deployment Strategy

Do not generate source code.

""";

            case AI_DESIGN -> """

Generate:

Agent Architecture

Memory Architecture

Tool Architecture

Execution Flow

Workflow Design

Multi-Agent Strategy

""";

            case DOCUMENT -> """

Generate professional document content.

Keep formatting clean.

Use professional language.

""";

        };

    }

}
