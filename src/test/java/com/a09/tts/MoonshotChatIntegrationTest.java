package com.a09.tts;

import com.a09.tts.service.MoonshotChatClient;
import com.a09.tts.service.impl.AccessibilityServiceImpl;
import com.a09.tts.service.impl.PPTServiceImpl;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MoonshotChatIntegrationTest {
    @TempDir
    Path tempDir;

    @Test
    void stripsVersionSuffixBecauseSpringAiAppendsIt() {
        String moonshotUrl = ReflectionTestUtils.invokeMethod(MoonshotChatClient.class,
                "normalizeBaseUrl", "https://api.moonshot.cn/v1");
        String gatewayUrl = ReflectionTestUtils.invokeMethod(MoonshotChatClient.class,
                "normalizeBaseUrl", "https://gateway.example.com/v1/");

        assertThat(moonshotUrl).isEqualTo("https://api.moonshot.cn");
        assertThat(gatewayUrl).isEqualTo("https://gateway.example.com");
    }

    @Test
    void missingApiKeyDoesNotInitializeCloudClient() {
        MoonshotChatClient client = new MoonshotChatClient(
                "", "https://api.moonshot.cn/v1", "test-model");

        assertThat(client.isConfigured()).isFalse();
        assertThatThrownBy(() -> client.generate("system", "user"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MOONSHOT_API_KEY");
    }

    @Test
    void studySummaryMarksSuccessfulCloudResponseAsAi() {
        MoonshotChatClient client = mock(MoonshotChatClient.class);
        when(client.isConfigured()).thenReturn(true);
        when(client.generate(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString())).thenReturn("AI 学习纪要");
        AccessibilityServiceImpl service = new AccessibilityServiceImpl(
                client, new com.a09.tts.security.UploadSecurityService(),
                mock(com.a09.tts.storage.ManagedObjectStorageService.class));

        Map<String, Object> result = service.generateStudySummary("学习内容");

        assertThat(result).containsEntry("source", "ai");
        assertThat(result).containsEntry("summary", "AI 学习纪要");
    }

    @Test
    void studySummaryFallsBackLocallyWhenCloudFails() {
        MoonshotChatClient client = mock(MoonshotChatClient.class);
        when(client.isConfigured()).thenReturn(true);
        when(client.generate(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString())).thenThrow(new IllegalStateException("network"));
        AccessibilityServiceImpl service = new AccessibilityServiceImpl(
                client, new com.a09.tts.security.UploadSecurityService(),
                mock(com.a09.tts.storage.ManagedObjectStorageService.class));

        Map<String, Object> result = service.generateStudySummary("学习内容");

        assertThat(result).containsEntry("source", "local");
        assertThat((String) result.get("summary")).contains("学习纪要", "学习内容");
    }

    @Test
    void coursewareGenerationUsesSharedChatClient() {
        MoonshotChatClient client = mock(MoonshotChatClient.class);
        when(client.generate(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.contains("PPT正文"))).thenReturn("课件结果");
        PPTServiceImpl service = new PPTServiceImpl(client);

        String result = ReflectionTestUtils.invokeMethod(service,
                "generateCoursewareContent", "PPT正文");

        assertThat(result).isEqualTo("课件结果");
    }

    @Test
    void coursewareExtractsPptxLocallyBeforeCallingChat() throws Exception {
        Path pptx = tempDir.resolve("lesson.pptx");
        try (XMLSlideShow show = new XMLSlideShow()) {
            XSLFTextBox textBox = show.createSlide().createTextBox();
            textBox.setText("第一章 牛顿运动定律");
            try (var output = Files.newOutputStream(pptx)) {
                show.write(output);
            }
        }
        MoonshotChatClient client = mock(MoonshotChatClient.class);
        when(client.generate(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.contains("第一章 牛顿运动定律")))
                .thenReturn("本地提取后的讲稿");
        PPTServiceImpl service = new PPTServiceImpl(client);

        String result = service.processPptAndGenerateContent(pptx, "lesson.pptx");

        assertThat(result).isEqualTo("本地提取后的讲稿");
    }

    @Test
    void coursewareGenerationRetriesAfterRateLimit() {
        MoonshotChatClient client = mock(MoonshotChatClient.class);
        when(client.generate(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString()))
                .thenThrow(new IllegalStateException("429 rate_limit_reached_error"))
                .thenReturn("重试后的课件结果");
        PPTServiceImpl service = new PPTServiceImpl(client);
        ReflectionTestUtils.setField(service, "rateLimitRetryDelayMs", 0L);

        String result = ReflectionTestUtils.invokeMethod(service,
                "generateCoursewareContent", "PPT正文");

        assertThat(result).isEqualTo("重试后的课件结果");
        verify(client, times(2)).generate(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void coursewareGenerationReturnsFriendlyMessageWhenRateLimitPersists() {
        MoonshotChatClient client = mock(MoonshotChatClient.class);
        when(client.generate(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString()))
                .thenThrow(new IllegalStateException("Organization Rate limit exceeded, status 429"));
        PPTServiceImpl service = new PPTServiceImpl(client);
        ReflectionTestUtils.setField(service, "rateLimitRetryDelayMs", 0L);

        String result = ReflectionTestUtils.invokeMethod(service,
                "generateCoursewareContent", "PPT正文");

        assertThat(result).isEqualTo("当前使用人数较多，AI 服务暂时繁忙，请稍后重试。");
        assertThat(result).doesNotContain("429", "rate_limit");
        verify(client, times(3)).generate(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString());
    }
}
