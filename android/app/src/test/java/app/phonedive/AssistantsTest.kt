package app.phonedive

import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantsTest {
    @Test fun modelIdsBecomeReadableNames() {
        assertEquals("DeepSeek Flash", Assistants.displayName("deepseek", "deepseek-flash"))
        assertEquals("Gemini 4 Live", Assistants.displayName("gemini_live", "gemini-4-live"))
        assertEquals("GPT Realtime 2.1 Mini", Assistants.displayName("openai_realtime", "gpt-realtime-2.1-mini"))
        assertEquals("Claude Sonnet", Assistants.displayName("claude", "sonnet"))
        assertEquals("Gemini 2.5 Flash", Assistants.displayName("openrouter", "google/gemini-2.5-flash"))
        assertEquals("Skydive", Assistants.displayName("skydive", ""))
        assertEquals("Llama 3 1", Assistants.displayName("custom", "llama-3-1"))
    }

    @Test fun everyProviderHasItsOwnId() {
        assertEquals(9, Assistants.all.map { it.id }.toSet().size)
    }

    @Test fun customCatalogAcceptsOpenAiAndSimpleShapes() {
        assertEquals(listOf("a", "b"), CustomProviderCatalog.parseModels("{\"data\":[{\"id\":\"a\"},{\"id\":\"b\",\"name\":\"Bee\"}]}").map { it.id })
        assertEquals(listOf("local"), CustomProviderCatalog.parseModels("{\"models\":[\"local\"]}").map { it.id })
        assertEquals("https://host/v1", CustomProviderCatalog.apiRoot("https://host/v1/chat/completions"))
    }
}
