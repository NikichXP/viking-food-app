package com.nikichxp.food

import com.nikichxp.food.ai.AIModel
import com.nikichxp.food.ai.AIModelService
import com.nikichxp.food.ai.AIPurpose
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AIModelTest {
    @Test
    fun `slug is safe for S3 keys and URLs`() {
        assertEquals("google-gemini-nano-banana-3", AIModel("google/gemini-nano-banana-3", setOf(AIPurpose.IMAGE)).slug)
        assertEquals("black-forest-labs-flux-2-klein-4b", AIModel("black-forest-labs/flux.2-klein-4b", setOf(AIPurpose.IMAGE)).slug)
    }

    @Test
    fun `every purpose has exactly one seeded default`() {
        AIPurpose.entries.forEach { p -> assertEquals(1, AIModelService.SEED.count { p in it.defaultFor }, "$p") }
    }
}
