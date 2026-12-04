package io.unitmesh.payment.shared.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.math.BigDecimal;

/**
 * Ensures ALL BigDecimal monetary values serialize as plain decimal JSON strings, never JSON numbers.
 */
@Configuration
public class JacksonConfig {

    @Bean
    public SimpleModule bigDecimalAsStringModule() {
        SimpleModule module = new SimpleModule("UnitMeshMoneyModule");
        module.addSerializer(BigDecimal.class, new JsonSerializer<>() {
            @Override
            public void serialize(BigDecimal value, JsonGenerator gen, SerializerProvider serializers) throws IOException {
                if (value == null) {
                    gen.writeNull();
                } else {
                    gen.writeString(value.toPlainString());
                }
            }
        });
        return module;
    }
}
