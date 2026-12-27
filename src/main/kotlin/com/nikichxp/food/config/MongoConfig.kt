package com.nikichxp.food.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.convert.converter.Converter
import org.springframework.data.convert.ReadingConverter
import org.springframework.data.convert.WritingConverter
import org.springframework.data.mongodb.core.convert.MongoCustomConversions
import java.time.LocalDate

@Configuration
class MongoConfig {
    /** LocalDate as "2026-12-10": the default (midnight in the JVM time zone) shifts days when the zone differs. */
    @Bean
    fun mongoCustomConversions() = MongoCustomConversions(listOf(LocalDateWriter, LocalDateReader))

    @WritingConverter
    object LocalDateWriter : Converter<LocalDate, String> {
        override fun convert(source: LocalDate) = source.toString()
    }

    @ReadingConverter
    object LocalDateReader : Converter<String, LocalDate> {
        override fun convert(source: String): LocalDate = LocalDate.parse(source)
    }
}
