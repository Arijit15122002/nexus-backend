package com.arijit.nexus_backend.ai.executor.service;

import com.arijit.nexus_backend.message.entity.Message;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class ContextAssemblyService {

    @Value("${orka.chat.memory-section-characters:12000}")
    private int sectionLimit = 12000;

    public String assembleContext(List<Message> relevant, List<Message> recent, List<String> summaries) {
        if (relevant.isEmpty() && recent.isEmpty() && summaries.isEmpty()) {
            return "";
        }
        StringBuilder memoryText = new StringBuilder();
        for (Message message : relevant) {
            if (!append(memoryText, message.getRole() + ": ", message.getContent())) {
                break;
            }
        }
        StringBuilder recentText = new StringBuilder();
        for (int i = recent.size() - 1; i >= 0; i--) {
            Message message = recent.get(i);
            StringBuilder entry = new StringBuilder();
            boolean complete = append(entry, message.getRole() + ": ", message.getContent(),
                    sectionLimit - recentText.length());
            recentText.insert(0, entry);
            if (!complete) {
                break;
            }
        }
        StringBuilder summaryText = new StringBuilder();
        for (String summary : summaries) {
            if (!append(summaryText, "", summary)) {
                break;
            }
        }
        return "================= MEMORY =================\n" + memoryText
                + "================= RECENT =================\n" + recentText
                + "================= SUMMARIES =================\n" + summaryText;
    }

    private boolean append(StringBuilder target, String label, String content) {
        return append(target, label, content, sectionLimit - target.length());
    }

    private static boolean append(StringBuilder target, String label, String content, int remaining) {
        if (content == null || content.isEmpty()) {
            return true;
        }
        if (remaining <= label.length() + 1) {
            return false;
        }
        int end = Math.min(content.length(), remaining - label.length() - 1);
        boolean complete = end == content.length();
        if (!complete && end > 0 && Character.isHighSurrogate(content.charAt(end - 1))) {
            end--;
        }
        target.append(label).append(content, 0, end).append('\n');
        return complete;
    }
}
