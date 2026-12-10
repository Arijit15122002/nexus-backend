package com.arijit.nexus_backend.ai.response.parser.domain;

import com.arijit.nexus_backend.ai.response.dto.ResponseSection;
import com.arijit.nexus_backend.ai.response.entity.SectionType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
public class CodeResponseParser
        implements DomainResponseParser {

    private static final Pattern FILE_PATTERN =
            Pattern.compile(
                    "^\\h*(?:#{1,6}\\h+)?(?:\\*\\*)?FILE:\\h*(?:\\*\\*)?`?([^\\r\\n`*]+?)`?(?:\\*\\*)?\\h*\\R"
                            + "(?:\\s*LANGUAGE:\\h*([^\\r\\n]+)\\R)?",
                    Pattern.MULTILINE | Pattern.CASE_INSENSITIVE
            );
    private static final Pattern CLOSING_FENCE = Pattern.compile("(?m)^\\h*```\\h*\\r?$");

    @Override
    public List<ResponseSection> parse(
            String rawResponse
    ) {

        List<ResponseSection> sections =
                new ArrayList<>();

        if (
                rawResponse == null
                        || rawResponse.isBlank()
        ) {
            return sections;
        }

        Matcher matcher =
                FILE_PATTERN.matcher(rawResponse);

        log.info(
                "RAW RESPONSE LENGTH = {}",
                rawResponse.length()
        );

        int order = 1;
        var positions = new java.util.HashMap<String, Integer>();

        boolean found = matcher.find();
        while (found) {

            String filePath =
                    matcher.group(1).trim().replace('\\', '/');
            while (filePath.startsWith("./")) {
                filePath = filePath.substring(2);
            }

            String language = matcher.group(2);
            if (language == null) {
                int dot = filePath.lastIndexOf('.');
                language = dot > filePath.lastIndexOf('/') ? filePath.substring(dot + 1) : "text";
            }
            language = language.strip().toLowerCase(java.util.Locale.ROOT);

            int start = matcher.end();
            found = matcher.find();
            String code = rawResponse.substring(start, found ? matcher.start() : rawResponse.length()).strip();
            if (code.startsWith("```")) {
                int firstLine = code.indexOf('\n');
                Matcher fences = CLOSING_FENCE.matcher(code);
                int end = -1;
                while (fences.find()) {
                    end = fences.start();
                }
                if (firstLine < 0 || end <= firstLine) {
                    continue;
                }
                code = code.substring(firstLine + 1, end).stripTrailing();
            }
            if (code.isBlank()) {
                continue;
            }

            Integer previous = positions.get(filePath);
            ResponseSection section = ResponseSection.builder()

                            .sectionType(
                                    SectionType.CODE
                            )

                            .title(
                                    filePath
                            )

                            .content(
                                    code
                            )

                            .language(
                                    language
                            )

                            .order(
                                    previous == null ? order++ : previous + 1
                            )

                            .importance(10)

                            .collapsible(true)

                            .searchable(true)

                            .exportable(true)

                            .renderMode(
                                    "CODE_EDITOR"
                            )

                            .build();
            if (previous == null) {
                positions.put(filePath, sections.size());
                sections.add(section);
            } else {
                sections.set(previous, section);
            }

        }

        /*
         * fallback
         */

        if (sections.isEmpty()) {

            sections.add(

                    ResponseSection.builder()

                            .sectionType(
                                    SectionType.TEXT
                            )

                            .title(
                                    "Response"
                            )

                            .content(
                                    rawResponse
                            )

                            .order(1)

                            .importance(10)

                            .renderMode(
                                    "TEXT_VIEW"
                            )

                            .build()

            );

        }

        log.info(
                "Parsed {} code artifacts",
                sections.size()
        );

        return sections;

    }

}
