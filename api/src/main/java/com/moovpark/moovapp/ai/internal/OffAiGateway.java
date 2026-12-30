package com.moovpark.moovapp.ai.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;

/** Chưa có engine AI: mọi lượt bị chặn ở bước 1 ({@code AI_OFF}) nên không lượt nào tới đây. Là mặc định ở prod. */
@Component
@ConditionalOnProperty(name = "moovapp.ai.mode", havingValue = "off", matchIfMissing = true)
class OffAiGateway implements AiGateway {

    @Override
    public boolean available() {
        return false;
    }

    @Override
    public com.moovpark.moovapp.ai.ParentPulseAi.Result parentPulse(UUID requestId, com.moovpark.moovapp.ai.ParentPulseAi.Request input) {
        throw new AiGatewayException("AI_OFF", "Cổng AI đang tắt");
    }

    @Override
    public PronunciationResult pronounce(UUID requestId, String text, String language, byte[] audio, String contentType) {
        throw new AiGatewayException("AI_OFF", "Cổng AI đang tắt");
    }

    @Override
    public SentenceCheck checkSentence(String text, String language) {
        throw new AiGatewayException("AI_OFF", "Cổng AI đang tắt");
    }

    @Override
    public String hint(UUID requestId, HintInput input) {
        throw new AiGatewayException("AI_OFF", "Cổng AI đang tắt");
    }

    @Override
    public CodeDebugResult codeDebug(UUID requestId, CodeDebugInput input) {
        throw new AiGatewayException("AI_OFF", "Cổng AI đang tắt");
    }

    @Override
    public String buddy(UUID requestId, BuddyInput input) {
        throw new AiGatewayException("AI_OFF", "Cổng AI đang tắt");
    }

    @Override
    public GeneratedActivity generateActivity(UUID requestId, ActivityDraftInput input) {
        throw new AiGatewayException("AI_OFF", "Cổng AI đang tắt");
    }

    @Override
    public AiWritingGrade gradeWriting(UUID requestId, WritingInput input) {
        throw new AiGatewayException("AI_OFF", "Cổng AI đang tắt");
    }

    @Override
    public AiSpeakingGrade gradeSpeaking(UUID requestId, SpeakingInput input) {
        throw new AiGatewayException("AI_OFF", "Cổng AI đang tắt");
    }

    @Override
    public LookupResult lookup(UUID requestId, LookupInput input) {
        throw new AiGatewayException("AI_OFF", "Cổng AI đang tắt");
    }

    @Override
    public GeneratedOutline generateOutline(UUID requestId, OutlineInput input) {
        throw new AiGatewayException("AI_OFF", "Cổng AI đang tắt");
    }

    @Override
    public GeneratedActivity translateActivity(UUID requestId, String targetLanguage, String sourceLanguage, String type, String title, JsonNode content) {
        throw new AiGatewayException("AI_OFF", "Cổng AI đang tắt");
    }

    @Override
    public List<TranslatedText> translateTexts(UUID requestId, String targetLanguage, List<TextItem> texts) {
        throw new AiGatewayException("AI_OFF", "Cổng AI đang tắt");
    }

    @Override
    public ExtractedText extractText(UUID requestId, org.springframework.core.io.Resource file, String fileName, String contentType) {
        throw new AiGatewayException("AI_OFF", "Cổng AI đang tắt");
    }

    @Override
    public SpeechAudio synthesizeSpeech(UUID requestId, String text, String language, SpeechOptions options) {
        throw new AiGatewayException("AI_OFF", "Cổng AI đang tắt");
    }

    @Override
    public SpeechAudio synthesizeLines(UUID requestId, java.util.List<com.moovpark.moovapp.content.ListeningScripts.Line> lines, String language, int speedPercent, int pauseMs) {
        throw new AiGatewayException("AI_OFF", "Cổng AI đang tắt");
    }
}
