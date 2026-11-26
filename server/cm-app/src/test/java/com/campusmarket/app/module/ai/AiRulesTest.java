package com.campusmarket.app.module.ai;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * AI 域纯规则单测：模型输出的 JSON 围栏剥离。
 */
class AiRulesTest {

    private String extract(String raw) throws Exception {
        AiService service = new AiService(null, null, null, null, null);
        Method m = AiService.class.getDeclaredMethod("extractJson", String.class);
        m.setAccessible(true);
        return (String) m.invoke(service, raw);
    }

    @Test
    @DisplayName("模型输出带 ```json 围栏时剥离，裸 JSON 原样返回")
    void extractJsonFence() throws Exception {
        assertEquals("{\"title\":\"a\"}", extract("{\"title\":\"a\"}"));
        assertEquals("{\"title\":\"a\"}", extract("  {\"title\":\"a\"}  "));
        assertEquals("{\"title\":\"a\"}", extract("```json\n{\"title\":\"a\"}\n```"));
        assertEquals("{\"title\":\"a\"}", extract("```\n{\"title\":\"a\"}\n```"));
    }
}
