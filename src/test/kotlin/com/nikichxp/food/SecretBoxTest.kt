package com.nikichxp.food

import com.nikichxp.food.config.AppProperties
import com.nikichxp.food.config.SecretBox
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Base64

class SecretBoxTest {
    private val box = SecretBox(AppProperties(secretKey = Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })))

    @Test
    fun `round-trips and uses a fresh iv each time`() {
        val a = box.encrypt("hunter2")
        assertThat(box.decrypt(a)).isEqualTo("hunter2")
        assertThat(box.encrypt("hunter2")).isNotEqualTo(a)
    }
}
