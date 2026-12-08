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
                    "^\\h*FILE:\\h*([^\\r\\n]+)\\R\\s*LANGUAGE:\\h*([^\\r\\n]+)\\R",
                    Pattern.MULTILINE | Pattern.CASE_INSENSITIVE
            );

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

        boolean found = matcher.find();
        while (found) {

            String filePath =
                    matcher.group(1).trim();

            String language =
                    matcher.group(2).trim().toLowerCase();

            int start = matcher.end();
            found = matcher.find();
            String code = rawResponse.substring(start, found ? matcher.start() : rawResponse.length()).strip();
            if (code.startsWith("```")) {
                int firstLine = code.indexOf('\n');
                if (firstLine < 0 || !code.endsWith("```") || firstLine >= code.length() - 3) {
                    continue;
                }
                code = code.substring(firstLine + 1, code.length() - 3).stripTrailing();
            }
            if (code.isBlank()) {
                continue;
            }

            sections.add(

                    ResponseSection.builder()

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
                                    order++
                            )

                            .importance(10)

                            .collapsible(true)

                            .searchable(true)

                            .exportable(true)

                            .renderMode(
                                    "CODE_EDITOR"
                            )

                            .build()

            );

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
